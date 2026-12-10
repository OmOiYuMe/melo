/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.together

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import `in`.melo.data.Music
import `in`.melo.data.MusicKind
import `in`.melo.data.youtube.YTM_TRACK_PREFIX
import `in`.melo.playback.isQueued
import `in`.melo.playback.StableSessionPlayer
import `in`.melo.playback.musicOf
import `in`.melo.playback.playableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Keeps this device's player and its room in step. Lives in the playback service, so a room
 * survives the app going to the background and the screen going off, which is most of what
 * listening together looks like.
 *
 * **On the host** the player is the truth. Its changes (track, queue, play, pause, seek) are
 * published, each pinned to the server instant it happened at, and a slow check re-anchors the room
 * when the host's own playback stalled. Songs a listener adds arrive in the room's queue and are put
 * into the host's player right after the song they follow.
 *
 * **On a listener** the room is the truth. Its state is written straight to the deck underneath the
 * session player, so nothing this class does comes back to it as a command, while the listener's own
 * seeks and queue changes are refused at the session ([StableSessionPlayer.gate]). Pausing stays the
 * listener's own: it mutes this device, and playing again catches up with the room.
 *
 * Following converges on [Together.roomPositionMs], the room's position read on this device's
 * clock. A seek is audible, so drift is corrected only past [DRIFT_LIMIT_MS] on a few readings in a
 * row, then left to settle; a correction also learns how long this device takes to start again
 * after a seek ([seekLeadMs]) and aims that far ahead next time.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class TogetherSync(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Read fresh every time: the service may rebuild its players. */
    private val session: () -> StableSessionPlayer?,
) {
    private var stateJob: Job? = null
    private var tickJob: Job? = null
    private var listening: StableSessionPlayer? = null

    // Host side: what was last sent, so nothing is sent twice before its echo lands.
    private var sentQueue: List<String>? = null
    /**
     * Every song the host's own player has put in the room. A song in the room's queue that is not
     * here came from a listener; one the host removed is here, so a stale queue frame cannot bring
     * it back.
     */
    private val known = mutableSetOf<String>()
    private var sentTrackId: String? = null
    private var sentPlaying: Boolean? = null
    private var trackDirty = true
    private var seekDirty = false
    private var publishJob: Job? = null
    private var lastHostCheckMs = 0L

    // Listener side.
    private var loadingId: String? = null
    private var alignedSeq = -1L
    private var lastAnchor: Triple<Long, Long, Boolean>? = null
    private var driftStrikes = 0
    private var driftCooldownUntilMs = 0L
    /** The listener paused this device; the room plays on without it until they play again. */
    @Volatile private var locallyPaused = false
    private var seekLeadMs = 0L
    private var correctedAtMs = 0L
    private val settledDrift = ArrayList<Long>(SETTLE_READINGS)

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!Together.state.value.isHost) return
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) trackDirty = true
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_POSITION_DISCONTINUITY)) schedulePublish()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex) seekDirty = true
        }
    }

    fun start() {
        val player = session() ?: return
        listening = player
        player.addListener(listener)
        player.gate = StableSessionPlayer.CommandGate(::allows)
        stateJob = scope.launch {
            Together.state.map { Role(it.code, it.isHost, it.connection == Together.Connection.LIVE) }
                .distinctUntilChanged()
                .collect { onRole(it) }
        }
        scope.launch {
            Together.state.map { it.queue.seq to it.playback.seq }.distinctUntilChanged().collect { onRoomChanged() }
        }
    }

    fun stop() {
        stateJob?.cancel(); tickJob?.cancel(); publishJob?.cancel()
        listening?.removeListener(listener)
        listening?.gate = null
        listening = null
    }

    private data class Role(val code: String?, val host: Boolean, val live: Boolean)

    private fun onRole(role: Role) {
        tickJob?.cancel()
        resetHost(); resetListener()
        if (role.code == null) {
            locallyPaused = false
            return
        }
        if (!role.host) deck()?.repeatMode = Player.REPEAT_MODE_OFF
        tickJob = scope.launch {
            while (isActive) {
                if (Together.state.value.isHost) hostTick() else reconcile()
                delay(TICK_MS)
            }
        }
        if (role.host && role.live) schedulePublish()
    }

    private fun onRoomChanged() {
        val room = Together.state.value
        if (!room.inRoom) return
        if (room.isHost) adoptGuestAdditions() else reconcile()
    }

    private fun deck(): Player? = session()?.current

    /** The session's answer to a controller: a listener may pause and play, and nothing else that moves the music. */
    private fun allows(command: Int, playWhenReady: Boolean): Boolean {
        val room = Together.state.value
        if (!room.following) return true
        return when (command) {
            Player.COMMAND_PLAY_PAUSE -> {
                locallyPaused = !playWhenReady
                if (playWhenReady) {
                    // Coming back is a catch-up with the room, not a control sent to it.
                    alignedSeq = -1
                    scope.launch { reconcile() }
                    false
                } else true
            }
            else -> {
                if (command in SKIP_AND_SEEK) explainRefusal()
                false
            }
        }
    }

    private var explainedAtMs = 0L

    /** A skip or a seek that does nothing would look broken: say once in a while who has the controls. */
    private fun explainRefusal() {
        val now = SystemClock.elapsedRealtime()
        if (now - explainedAtMs < EXPLAIN_EVERY_MS) return
        explainedAtMs = now
        Together.notice(`in`.melo.R.string.together_host_controls)
    }

    // ------------------------------------------------------------------------------------ host --

    private fun resetHost() {
        sentQueue = null; sentTrackId = null; sentPlaying = null
        known.clear()
        trackDirty = true; seekDirty = false
    }

    private fun schedulePublish() {
        publishJob?.cancel()
        publishJob = scope.launch { delay(PUBLISH_DEBOUNCE_MS); publish() }
    }

    private fun publish() {
        val room = Together.state.value
        if (!room.isHost || room.connection != Together.Connection.LIVE) return
        val player = session() ?: return
        val index = player.currentMediaItemIndex
        val current = player.currentMediaItem
        val position = player.currentPosition.coerceAtLeast(0)
        val playing = player.playWhenReady
        if (current == null || !shareable(current)) {
            // Off the catalogue (a file on this phone): nobody else can play it, so the room waits.
            if (sentPlaying != false) { Together.pause(Together.roomPositionMs() ?: 0); sentPlaying = false }
            return
        }
        val queue = buildList {
            for (i in index until player.mediaItemCount) {
                val item = player.getMediaItemAt(i)
                if (shareable(item)) add(roomTrack(item))
                if (size >= MAX_QUEUE) break
            }
        }
        val ids = queue.map(RoomTrack::videoId)
        if (ids != sentQueue && ids != room.queue.items.drop(room.queue.index.coerceAtLeast(0)).map(RoomTrack::videoId)) {
            Together.setQueue(queue, 0)
        }
        sentQueue = ids
        known += ids
        val anchor = Together.serverNowMs()
        if (trackDirty || sentTrackId != current.mediaId) {
            Together.setTrack(roomTrack(current), position, playing, 0, anchor)
            sentTrackId = current.mediaId; sentPlaying = playing
            trackDirty = false; seekDirty = false
            return
        }
        if (sentPlaying != playing) {
            if (playing) Together.play(position, anchor) else Together.pause(position)
            sentPlaying = playing; seekDirty = false
            return
        }
        if (seekDirty) {
            Together.seek(position, anchor)
            seekDirty = false
        }
    }

    /**
     * Re-anchors the room when the host's own playback stalled (buffering, a blend that ran long),
     * since the room's clock ran on meanwhile and every listener would be ahead of the host.
     */
    private fun hostTick() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastHostCheckMs < HOST_CHECK_MS) return
        lastHostCheckMs = now
        val room = Together.state.value
        if (room.connection != Together.Connection.LIVE || !room.clockSynced) return
        if (sentQueue == null) { schedulePublish(); return }
        val player = session() ?: return
        if (!player.playWhenReady || player.playbackState != Player.STATE_READY || !room.playback.isPlaying) return
        if (player.currentMediaItem?.mediaId != room.playback.track?.videoId) return
        val want = Together.roomPositionMs() ?: return
        val actual = player.currentPosition
        if (abs(actual - want) > HOST_DRIFT_LIMIT_MS) {
            Log.i(TAG, "re-anchoring the room by ${actual - want}ms")
            Together.seek(actual, Together.serverNowMs())
        }
    }

    /** Puts songs a listener added to the room's queue into the host's player, after the song they follow. */
    private fun adoptGuestAdditions() {
        val room = Together.state.value
        if (sentQueue == null) return
        val player = session() ?: return
        val roomIds = room.queue.items.drop(room.queue.index.coerceAtLeast(0))
        val added = roomIds.withIndex().filter { (_, track) -> track.videoId !in known }
        if (added.isEmpty()) return
        val deck = deck() ?: return
        val start = player.currentMediaItemIndex.coerceAtLeast(0)
        for ((position, track) in added) {
            val before = roomIds.getOrNull(position - 1)?.videoId
            var at = deck.mediaItemCount
            if (before != null) {
                for (i in start until deck.mediaItemCount) if (deck.getMediaItemAt(i).mediaId == before) { at = i + 1; break }
            }
            deck.addMediaItem(at.coerceIn(0, deck.mediaItemCount), playableItem(context, music(track), queued = true))
        }
        known += added.map { it.value.videoId }
        schedulePublish()
    }

    // -------------------------------------------------------------------------------- listener --

    private fun resetListener() {
        loadingId = null; alignedSeq = -1; lastAnchor = null; driftStrikes = 0
    }

    private fun reconcile() {
        val room = Together.state.value
        if (!room.following) return
        val deck = deck() ?: return
        val target = room.playback
        val track = target.track ?: run { if (deck.playWhenReady) deck.pause(); return }
        if (deck.currentMediaItem?.mediaId != track.videoId) { load(room); return }
        loadingId = null
        reconcileQueue(room, deck)
        if (locallyPaused) { if (deck.playWhenReady) deck.pause(); return }
        // A chime or a call holds the audio for a moment; the playhead is frozen, not behind.
        if (deck.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return
        if (!target.isPlaying) {
            if (deck.playWhenReady) deck.pause()
            if (abs(deck.currentPosition - target.positionMs) > PAUSED_TOLERANCE_MS) deck.seekTo(target.positionMs)
            return
        }
        // A playing room cannot be joined in time on an unmeasured clock.
        if (!room.clockSynced) return
        val want = Together.roomPositionMs() ?: return
        if (!deck.playWhenReady) {
            deck.seekTo(want + seekLeadMs)
            deck.play()
            correctedAtMs = SystemClock.elapsedRealtime()
            settledDrift.clear()
            alignedSeq = target.seq
            return
        }
        if (deck.playbackState != Player.STATE_READY) { driftStrikes = 0; return }
        val drift = deck.currentPosition - want
        val now = SystemClock.elapsedRealtime()
        // The settled readings after a correction say how late this device restarts. One reading
        // is noisy and a cold start is far slower than a seek, so average a few and move part way.
        if (correctedAtMs != 0L && now - correctedAtMs > SETTLE_MS) {
            settledDrift += drift
            if (settledDrift.size >= SETTLE_READINGS) {
                val late = settledDrift.average().toLong()
                settledDrift.clear()
                correctedAtMs = 0L
                seekLeadMs = (seekLeadMs - (late / 2).coerceIn(-MAX_LEAD_STEP_MS, MAX_LEAD_STEP_MS)).coerceIn(0, MAX_SEEK_LEAD_MS)
            }
        }
        val anchor = Triple(target.anchorMs, target.positionMs, target.isPlaying)
        if (target.seq != alignedSeq) {
            alignedSeq = target.seq
            val moved = anchor != lastAnchor
            lastAnchor = anchor
            // A control the host just made: everyone lands on it, not only those past the drift limit.
            if (moved && abs(drift) > ALIGN_TOLERANCE_MS) { correct(deck, want, now); return }
        }
        if (abs(drift) <= DRIFT_LIMIT_MS) { driftStrikes = 0; return }
        if (now < driftCooldownUntilMs || ++driftStrikes < DRIFT_STRIKES) return
        Log.i(TAG, "correcting ${drift}ms of drift")
        driftStrikes = 0
        driftCooldownUntilMs = now + DRIFT_COOLDOWN_MS
        correct(deck, want, now)
    }

    private fun correct(deck: Player, want: Long, now: Long) {
        deck.seekTo(want + seekLeadMs)
        correctedAtMs = now
        settledDrift.clear()
    }

    /** Puts the room's running order on this player, prepared where the room is. */
    private fun load(room: Together.State) {
        val track = room.playback.track ?: return
        if (loadingId == track.videoId) return
        loadingId = track.videoId
        scope.launch {
            val index = roomQueueIndexOf(room.queue, room.playback, track.videoId)
            val queue = if (index >= 0) room.queue.items else listOf(track)
            val start = if (index >= 0) index else 0
            val items = withContext(Dispatchers.Default) { queue.map { playableItem(context, music(it), queued = !it.fromAutoplay) } }
            val deck = deck() ?: run { loadingId = null; return@launch }
            // Read after the build: the room has moved on while the items were made.
            val startAt = Together.roomPositionMs() ?: room.playback.positionMs
            deck.setMediaItems(items, start, startAt + if (room.playback.isPlaying) seekLeadMs else 0)
            deck.prepare()
            alignedSeq = room.playback.seq
            lastAnchor = Triple(room.playback.anchorMs, room.playback.positionMs, room.playback.isPlaying)
            if (room.playback.isPlaying && room.clockSynced && !locallyPaused) {
                deck.play()
                correctedAtMs = SystemClock.elapsedRealtime()
            }
        }
    }

    /** Keeps what follows the current song equal to the room's, without touching the song itself. */
    private fun reconcileQueue(room: Together.State, deck: Player) {
        val at = roomQueueIndexOf(room.queue, room.playback, room.playback.track?.videoId)
        if (at < 0) return
        val want = room.queue.items.drop(at + 1)
        val current = deck.currentMediaItemIndex
        val have = (current + 1 until deck.mediaItemCount).map { deck.getMediaItemAt(it).mediaId }
        if (have == want.map(RoomTrack::videoId)) return
        if (current + 1 < deck.mediaItemCount) deck.removeMediaItems(current + 1, deck.mediaItemCount)
        deck.addMediaItems(want.map { playableItem(context, music(it), queued = !it.fromAutoplay) })
    }

    companion object {
        private const val TAG = "MeloTogether"
        const val TICK_MS = 700L
        /** Past this two phones in one room are heard as an echo; below it two decoders simply differ. */
        const val DRIFT_LIMIT_MS = 250L
        const val DRIFT_STRIKES = 3
        const val DRIFT_COOLDOWN_MS = 6_000L
        const val PAUSED_TOLERANCE_MS = 400L
        const val ALIGN_TOLERANCE_MS = 150L
        const val SETTLE_MS = 2_500L
        const val MAX_SEEK_LEAD_MS = 1_500L
        const val SETTLE_READINGS = 3
        const val MAX_LEAD_STEP_MS = 400L
        const val PUBLISH_DEBOUNCE_MS = 150L
        const val HOST_CHECK_MS = 2_000L
        const val HOST_DRIFT_LIMIT_MS = 400L
        const val EXPLAIN_EVERY_MS = 4_000L
        /** The controls a listener reaches for to move the music, which only the host can. */
        private val SKIP_AND_SEEK = setOf(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
            Player.COMMAND_SEEK_BACK, Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_SET_SHUFFLE_MODE, Player.COMMAND_SET_REPEAT_MODE,
        )
        /** The current song and the 25 after it, the server's own limit. */
        const val MAX_QUEUE = 26

        /** Whether another device can play this item: a catalogue track, not a file or an add-on row. */
        fun shareable(item: MediaItem): Boolean = shareableId(item.mediaId)

        fun shareableId(id: String): Boolean = id.startsWith("spotify:track:") || id.startsWith(YTM_TRACK_PREFIX)

        /** A song of this player for the room; one nobody queued (the album running on, autoplay) is filler. */
        fun roomTrack(item: MediaItem): RoomTrack = roomTrack(musicOf(item)).copy(fromAutoplay = !item.isQueued())

        fun roomTrack(music: Music): RoomTrack = RoomTrack(
            videoId = music.id, title = music.title, artist = music.subtitle, album = music.album,
            thumbnailUrl = music.imageUrl?.takeIf { it.startsWith("https://") },
            durationMs = music.durationMs.toLong().takeIf { it > 0 },
        )

        fun music(track: RoomTrack): Music = Music(
            id = track.videoId, title = track.title, subtitle = track.artist, kind = MusicKind.Track,
            imageUrl = track.thumbnailUrl, durationMs = (track.durationMs ?: 0).toInt(), album = track.album,
        )
    }
}
