/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import `in`.melo.data.settings.OutputPcmMode
import `in`.melo.playback.audio.DirectAudioProbe
import `in`.melo.playback.audio.OutputNegotiator
import `in`.melo.playback.audio.PcmEncoding
import `in`.melo.playback.audio.SourceDescriptor
import `in`.melo.playback.audio.bluetooth.BluetoothAudioTracker
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import `in`.melo.BuildConfig
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaLibraryService
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import `in`.melo.MainActivity
import `in`.melo.data.MusicSource
import `in`.melo.data.musicSourceOf
import `in`.melo.data.UsageAnalytics
import `in`.melo.data.preferences.SettingsStore
import `in`.melo.data.settings.BitPerfectMode
import `in`.melo.data.settings.BitPerfectSettings
import `in`.melo.playback.audio.bitperfect.AndroidIdleReleaseScheduler
import `in`.melo.playback.audio.bitperfect.BitPerfectAudioSink
import `in`.melo.playback.audio.bitperfect.BitPerfectOutput
import `in`.melo.playback.audio.bitperfect.BitPerfectRoutingSink
import `in`.melo.playback.audio.bitperfect.DacVolume
import `in`.melo.playback.audio.bitperfect.usb.UsbDirectDevices

@UnstableApi
/** Also Melo's library for Android Auto and other media browsers. */
class MeloPlaybackService : MediaLibraryService() {
    private var mediaSession: MediaLibrarySession? = null
    private var behavior: PlaybackBehavior? = null
    private var preloader: QueuePreloader? = null
    private var recovery: PlaybackRecovery? = null
    /** The deck the session is on, and the idle one the next blend starts its track on. They trade at every handoff. */
    private var player: ExoPlayer? = null
    private var spare: ExoPlayer? = null
    private var facade: StableSessionPlayer? = null
    private var crossfade: CrossfadeController? = null
    private var analyzer: `in`.melo.playback.smart.TrackAnalyzer? = null
    private var pipelineTracker: AudioPipelineTracker? = null
    private val transitionFilterA = TransitionFilterProcessor()
    private val transitionFilterB = TransitionFilterProcessor()
    private var activeFilter = transitionFilterA
    private var spareFilter = transitionFilterB
    /** Normalization gains by media id, worked out on Main and read by both sinks on the audio thread. */
    private val loudnessGains = java.util.concurrent.ConcurrentHashMap<String, Float>()
    private val loudnessA = LoudnessProcessor().apply { gainFor = { loudnessGains[it] ?: 1f } }
    private val loudnessB = LoudnessProcessor().apply { gainFor = { loudnessGains[it] ?: 1f } }
    private fun activeLoudness() = if (activeFilter === transitionFilterA) loudnessA else loudnessB
    private fun spareLoudness() = if (activeFilter === transitionFilterA) loudnessB else loudnessA
    private var discord: DiscordPresence? = null
    private var scrobbling: Scrobbling? = null
    private var carLyrics: CarLyrics? = null
    private var upgrader: LosslessUpgrader? = null
    private var together: `in`.melo.together.TogetherSync? = null
    // A failure in one of the service's side tasks (read-ahead, recovery, routing) is reported and
    // dropped: it must never take the player, and the music, down with it.
    private val effectsScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.Dispatchers.Main.immediate + kotlinx.coroutines.SupervisorJob() +
            kotlinx.coroutines.CoroutineExceptionHandler { _, error ->
                android.util.Log.e("MeloPlaybackService", "side task failed", error)
                `in`.melo.data.diagnostics.DiagnosticLog.record("recovered", "service task ${error.javaClass.name}")
                `in`.melo.data.CrashReporting.nonFatal("service task failed", error)
            },
    )
    /** The one source factory both decks read through, kept to build fresh decks when the output changes. */
    private var sources: MeloMediaSourceFactory? = null

    /**
     * Whether the decks in hand were built to open a float AudioTrack. Media3 decides that once, when
     * a renderer is made, so moving the output setting rebuilds both decks: see [rebuildPlayersForOutput].
     */
    private var configuredFloatOutput = false
    private var outputReconfigureJob: Job? = null
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private val bluetoothTracker by lazy { BluetoothAudioTracker(this) }

    /** The compressed format of the track the session deck is decoding, as the extractor read it. */
    @Volatile private var currentAudioInputFormat: Format? = null
    private val outputDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<AudioDeviceInfo>) = requestOutputReconfiguration()
        override fun onAudioDevicesRemoved(removedDevices: Array<AudioDeviceInfo>) = requestOutputReconfiguration()
    }

    /** What the session deck decodes and opens, published for the audio pipeline readout. Moves with the session. */
    private val outputListener = object : AnalyticsListener {
        override fun onAudioInputFormatChanged(
            eventTime: AnalyticsListener.EventTime, format: Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) {
            currentAudioInputFormat = format
            applyOutputRoute()
        }
        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime, decoderName: String,
            initializedTimestampMs: Long, initializationDurationMs: Long,
        ) = AudioOutputStatus.publishDecoder(decoderName)
        override fun onAudioTrackInitialized(eventTime: AnalyticsListener.EventTime, audioTrackConfig: AudioSink.AudioTrackConfig) =
            AudioOutputStatus.publishAudioTrack(audioTrackConfig.encoding, audioTrackConfig.sampleRate, audioTrackConfig.bufferSize)
    }

    override fun onCreate() {
        super.onCreate()
        `in`.melo.data.settings.MixSettings.bind(this)
        // YouTube Music requests have no known length: they use their own chain, keyed by track.
        val youtube = youTubeCacheChain(this)
        `in`.melo.data.addons.AddonResolver.init(this)
        // Both decks read through one factory, so the one arming reads the cache the other plays from.
        val sources = MeloMediaSourceFactory(this, ProgressiveMediaSource.Factory(DefaultDataSource.Factory(this)),
            ProgressiveMediaSource.Factory(youtube.kept).setLoadErrorHandlingPolicy(ResilientLoadPolicy()))
        this.sources = sources
        BitPerfectSettings.apply(SettingsStore.get(this).settings.value)
        configuredFloatOutput = shouldEnableFloatOutput()
        val deck = buildPlayer(sources, transitionFilterA, loudnessA, ownsSession = true)
        val standbyDeck = buildPlayer(sources, transitionFilterB, loudnessB, ownsSession = false)
        // One platform session for both, so the equalizer and other effects follow every handoff.
        standbyDeck.audioSessionId = deck.audioSessionId
        this.player = deck
        this.spare = standbyDeck
        analyzer = `in`.melo.playback.smart.TrackAnalyzer(this, `in`.melo.playback.smart.AutomixAudioCache(this, youtube.recent))
        val controller = createCrossfadeController()
        crossfade = controller
        val sessionPlayer = MixSessionPlayer(deck, controller)
        val player = StableSessionPlayer(sessionPlayer)
        facade = player
        controller.start()
        // Buffering between tracks is still listening: count the intent to play, not only sound.
        fun updateListening() = `in`.melo.data.MeloTelemetry.setPlaying(player.isPlaying ||
            (player.playWhenReady && player.playbackState == androidx.media3.common.Player.STATE_BUFFERING))
        var lastTelemetryTrack: String? = null
        var bufferingStartedAt: Long? = null
        var listeningStartedAt: Long? = null
        var listeningCatalog = "other"
        fun telemetryCatalog(): String = when (musicSourceOf(player.currentMediaItem?.mediaId.orEmpty())) {
            MusicSource.Spotify -> "spotify_catalog"
            MusicSource.YouTubeMusic -> "youtube_music"
            MusicSource.Local -> "local"
            MusicSource.Addon -> "addon"
        }
        fun recordTrackStart() {
            val id = player.currentMediaItem?.mediaId ?: return
            if (lastTelemetryTrack != id) {
                lastTelemetryTrack = id
                UsageAnalytics.playbackStarted(this, telemetryCatalog())
            }
        }
        fun finishListeningSegment(restart: Boolean = false) {
            val startedAt = listeningStartedAt
            val now = SystemClock.elapsedRealtime()
            if (startedAt != null) UsageAnalytics.playerPlayingTime(this, now - startedAt, listeningCatalog)
            listeningStartedAt = if (restart && player.isPlaying) now else null
            if (listeningStartedAt != null) listeningCatalog = telemetryCatalog()
        }
        fun finishBuffering() {
            val startedAt = bufferingStartedAt ?: return
            bufferingStartedAt = null
            UsageAnalytics.buffering(this, SystemClock.elapsedRealtime() - startedAt, telemetryCatalog())
        }
        fun errorCategory(error: PlaybackException): String = if (permanentYouTubeFailure(error) != null) "blocked" else when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_TIMEOUT -> "network"
            PlaybackException.ERROR_CODE_DRM_LICENSE_ACQUISITION_FAILED,
            PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED,
            PlaybackException.ERROR_CODE_DRM_DISALLOWED_OPERATION -> "authorization"
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> "decoder"
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "unavailable"
            else -> "other"
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    recordTrackStart()
                    if (listeningStartedAt == null) {
                        listeningCatalog = telemetryCatalog()
                        listeningStartedAt = SystemClock.elapsedRealtime()
                    }
                } else {
                    finishListeningSegment()
                }
                updateListening()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_BUFFERING) {
                    if (bufferingStartedAt == null) bufferingStartedAt = SystemClock.elapsedRealtime()
                } else {
                    finishBuffering()
                }
                updateListening()
            }
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                finishBuffering()
                // A track switched to a better copy is the same play, not a new one.
                if (reason != androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
                    mediaItem?.mediaId != lastTelemetryTrack) lastTelemetryTrack = null
                if (player.isPlaying) {
                    finishListeningSegment(restart = true)
                    recordTrackStart()
                }
            }
            override fun onPlayerError(error: PlaybackException) {
                finishBuffering()
                // An add-on copy that fails mid-play gives way to YouTube Music, at the same position.
                val failed = player.currentMediaItem
                // A switched copy is put back by LosslessUpgrader instead.
                if (failed != null && YouTubeUris.isYouTube(failed.localConfiguration?.uri) &&
                    !LosslessUpgrade.isMarked(failed.localConfiguration?.uri) &&
                    AddonPlayback.served.remove(failed.mediaId) != null) {
                    `in`.melo.data.addons.AddonResolver.forget(failed.mediaId)
                    player.prepare()
                    return
                }
                UsageAnalytics.playbackError(this@MeloPlaybackService, telemetryCatalog(), errorCategory(error))
                finishListeningSegment()
                updateListening()
            }
        })
        effectsScope.launch {
            while (kotlinx.coroutines.currentCoroutineContext().isActive) {
                kotlinx.coroutines.delay(60_000)
                if (player.isPlaying && listeningStartedAt != null) finishListeningSegment(restart = true)
            }
        }
        applyPreload(SettingsStore.get(this).settings.value.preloadUpcomingTracks)
        deck.addAnalyticsListener(PlaybackDiagnostics)
        deck.addAnalyticsListener(outputListener)
        deck.addAnalyticsListener(AudioPipelineTracker(this, player).also { it.start(); pipelineTracker = it })
        audioManager?.registerAudioDeviceCallback(outputDeviceCallback, null)
        applyOutputRoute()
        bluetoothTracker.start()
        effectsScope.launch {
            // A codec change (LDAC 24-bit to SBC) can turn float output on or off, which needs new decks;
            // anything else real only refreshes the route. The update time alone is not a change.
            bluetoothTracker.telemetry.map { it.copy(lastUpdatedMs = 0L) }.distinctUntilChanged()
                .drop(1).collect { requestOutputReconfiguration() }
        }
        effectsScope.launch {
            SettingsStore.get(this@MeloPlaybackService).settings.map { it.outputPcmMode to it.preferUsbDac }
                .distinctUntilChanged().drop(1).collect { requestOutputReconfiguration() }
        }
        startBitPerfect()
        preloader = QueuePreloader(this, player, effectsScope, youtube.recent).also { it.start() }
        recovery = PlaybackRecovery(this, player, effectsScope).also { it.start() }
        behavior = PlaybackBehavior(this, player).also { it.start() }
        discord = DiscordPresence(this, player, effectsScope).also { it.start() }
        scrobbling = Scrobbling(this, player, effectsScope).also { it.start() }
        // A Spotify track's YouTube match is known only once it plays, so READY is listened to as well.
        // A skip or a track running into the next keeps playing throughout: the transition is heard too.
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (player.isPlaying) `in`.melo.data.muzo.MuzoCatalogue.played(this@MeloPlaybackService, mediaItem?.mediaId)
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) `in`.melo.data.muzo.MuzoCatalogue.played(this@MeloPlaybackService, player.currentMediaItem?.mediaId)
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == androidx.media3.common.Player.STATE_READY && player.isPlaying) {
                    `in`.melo.data.muzo.MuzoCatalogue.played(this@MeloPlaybackService, player.currentMediaItem?.mediaId)
                }
            }
        })
        upgrader = LosslessUpgrader(
            this, player, effectsScope,
            audioFormat = { this.player?.audioFormat },
            blending = { crossfade?.transitioning == true },
        ).also { it.start() }
        EqualizerRuntime.start(this, effectsScope)
        EqualizerRuntime.setAudioSessionId(deck.audioSessionId)
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                spare?.takeIf { it.audioSessionId != audioSessionId }?.audioSessionId = audioSessionId
                EqualizerRuntime.setAudioSessionId(audioSessionId)
            }
            // The first track's loudness may only be known once it is read, hence READY too.
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                AudioOutputStatus.onTrackTransition()
                updateNormalization()
            }
            override fun onPlaybackStateChanged(playbackState: Int) = updateNormalization()
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = updateNormalization()
        })
        watchSleepTimer(player)
        val settings = SettingsStore.get(this)
        effectsScope.launch {
            settings.settings.map { it.audioNormalization to it.preloadUpcomingTracks }.distinctUntilChanged()
                .collect { (_, preload) ->
                    loudnessGains.clear()
                    updateNormalization()
                    applyPreload(preload)
                }
        }
        val intent = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        // Before the session: Auto must see the last track prepared (not IDLE / "tap to open").
        seedLastQueueIfEmpty(this, player)
        val car = AutoLibrary(this, effectsScope)
        mediaSession = MediaLibrarySession.Builder(this, player, car).setSessionActivity(intent).build().also(car::attach)
        carLyrics = CarLyrics(this, player, effectsScope).also { lyrics ->
            car.onCarPresence = lyrics::setCarConnected
            lyrics.start()
        }
        // A Together room follows or publishes this player for as long as the service runs.
        `in`.melo.together.Together.init(this)
        together = `in`.melo.together.TogetherSync(this, effectsScope) { facade }.also { it.start() }
        // The home-screen widgets and the Quick Settings tile draw what the player last did.
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                if (events.containsAny(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION, androidx.media3.common.Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        androidx.media3.common.Player.EVENT_TIMELINE_CHANGED, androidx.media3.common.Player.EVENT_MEDIA_METADATA_CHANGED))
                    `in`.melo.widget.WidgetBridge.publishPlayer(this@MeloPlaybackService, player)
            }
        })
    }
    /**
     * Pauses when the sleep timer runs out, the last seconds faded down, or as the last song it
     * allows ends. The player pauses that song at its very end, so none of the next one is heard.
     */
    private fun watchSleepTimer(player: androidx.media3.common.Player) {
        effectsScope.launch {
            SleepTimer.deadline.collectLatest { deadline ->
                if (deadline == null) return@collectLatest
                // Checked against the clock in short waits: a long one can oversleep a dozing CPU.
                while (true) {
                    val untilFade = deadline - SystemClock.elapsedRealtime() - SLEEP_FADE_MS
                    if (untilFade <= 0) break
                    kotlinx.coroutines.delay(untilFade.coerceAtMost(SLEEP_CHECK_MS))
                }
                val volume = player.volume
                try {
                    if (player.isPlaying) {
                        val start = SystemClock.elapsedRealtime()
                        while (true) {
                            val left = deadline - SystemClock.elapsedRealtime()
                            if (left <= 0) break
                            player.volume = volume * (left.toFloat() / (deadline - start).coerceAtLeast(1)).coerceIn(0f, 1f)
                            kotlinx.coroutines.delay(SLEEP_FADE_STEP_MS)
                        }
                    }
                    player.pause()
                } finally {
                    player.volume = volume
                }
                SleepTimer.cancel()
            }
        }
        effectsScope.launch {
            SleepTimer.songsLeft.collect { this@MeloPlaybackService.player?.pauseAtEndOfMediaItems = it == 1 }
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == androidx.media3.common.Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) SleepTimer.songFinished()
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && SleepTimer.songsLeft.value == 1 &&
                    reason == androidx.media3.common.Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) SleepTimer.cancel()
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                // The queue ran out first: nothing is left to pause.
                if (playbackState == androidx.media3.common.Player.STATE_ENDED && SleepTimer.songsLeft.value > 0) SleepTimer.cancel()
            }
        })
    }
    /** Works out (on Main) the gain a track plays at, for the sinks to read on the audio thread. */
    private fun primeLoudness(id: String?): Float? {
        if (id == null) return null
        val gain = if (SettingsStore.get(this).settings.value.audioNormalization) TrackLoudness.gainDb(this, id) else null
        val factor = TrackLoudness.linear(gain)
        if (loudnessGains.put(id, factor) != factor) {
            android.util.Log.i("MeloAudio", "normalization gain=${gain?.let { "%.1f".format(it) }}dB volume=${"%.2f".format(factor)}")
        }
        return gain
    }

    private fun nextMediaIdOf(deck: androidx.media3.common.Player): String? =
        deck.nextMediaItemIndex.takeIf { it in 0 until deck.mediaItemCount }?.let { deck.getMediaItemAt(it).mediaId }

    /** Points the session deck's loudness stage at its track and the one after it. */
    private fun updateNormalization() {
        val deck = player ?: return
        val id = deck.currentMediaItem?.mediaId
        val next = nextMediaIdOf(deck)
        val gain = primeLoudness(id)
        primeLoudness(next)
        activeLoudness().track(id, next)
        AudioPipeline.update { it.copy(normalizationGainDb = gain?.coerceAtMost(0f)) }
    }

    private fun applyPreload(preload: Boolean) {
        val config = if (preload) ExoPlayer.PreloadConfiguration(NEXT_TRACK_PRELOAD_US) else ExoPlayer.PreloadConfiguration.DEFAULT
        player?.preloadConfiguration = config
        spare?.preloadConfiguration = config
    }

    private val audioAttributes = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()

    /** Both decks, built alike; only which one handles focus and noisy differs, and it moves at every handoff. */
    private fun buildPlayer(
        sources: MeloMediaSourceFactory,
        filter: TransitionFilterProcessor,
        loudness: LoudnessProcessor,
        ownsSession: Boolean,
    ): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(this) {
            init {
                // Float only where the route advertises it (see shouldEnableFloatOutput): it is what carries
                // a hi-res sample to the hardware intact, and an OEM speaker mixer is not forced onto it.
                setEnableAudioFloatOutput(configuredFloatOutput)
                // c2.sec.flac.decoder advances one extra 232 ms timestamp per buffer when float PCM is
                // requested, so FLAC decodes through the platform software codec.
                // A decoder that fails to start hands over to the next one instead of stopping playback.
                setEnableDecoderFallback(true)
                setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
                    val software = mimeType == MimeTypes.AUDIO_FLAC || AudioOutputPolicy.softwareDecodersOnly
                    val selector = if (software) MediaCodecSelector.PREFER_SOFTWARE else MediaCodecSelector.DEFAULT
                    val candidates = selector.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
                    if (mimeType == MimeTypes.AUDIO_FLAC) candidates.filterNot { AudioOutputPolicy.isUnsafeFloatFlacDecoder(it.name) }
                    else candidates
                }
            }
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
                // On the float path Sonic does not run, so the AudioTrack itself carries the speed.
                val output = DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams || enableFloatOutput)
                    // With the track carrying speed, Media3 sizes its buffer for 8x playback: 4 s at 1x.
                    // The transition filter is applied before that buffer and deck volume after it, so a
                    // blend's sweep would be heard seconds behind its fade. The usual buffer keeps them together.
                    .setAudioTrackBufferSizeProvider { minBufferBytes, encoding, outputMode, frameSize, sampleRate, bitrate, _ ->
                        DefaultAudioSink.AudioTrackBufferSizeProvider.DEFAULT
                            .getBufferSizeInBytes(minBufferBytes, encoding, outputMode, frameSize, sampleRate, bitrate, 1.0)
                    }
                    .apply { if (BuildConfig.BUILD_TYPE == "debug") setAudioProcessors(arrayOf(SignalProbe())) }.build()
                // Only the deck the listener hears reports its format; the other may be decoding the next track.
                val audible = { filter === activeFilter }
                val precision = `in`.melo.playback.audio.PrecisionAudioSink(output,
                    `in`.melo.playback.audio.DspChain(filter, loudness), enableFloatOutput,
                    preferredOutputEncodingProvider = { format -> resolvePreferredOutputEncoding(format) },
                    isAudible = audible)
                // In front of everything else: a track the bit-perfect output can carry skips the DSP
                // chain and Media3's sink altogether.
                return BitPerfectRoutingSink(
                    NormalizingAudioSink(precision, audible),
                    BitPerfectAudioSink(BitPerfectOutput.forContext(context), idleScheduler = AndroidIdleReleaseScheduler()),
                )
            }
        }
        return ExoPlayer.Builder(this, renderers).setMediaSourceFactory(sources)
            .setAudioAttributes(audioAttributes, ownsSession)
            .setHandleAudioBecomingNoisy(ownsSession).setWakeMode(C.WAKE_MODE_NETWORK).build()
    }

    /** Only one deck may hold audio focus: two would have Media3 pause the outgoing track instead of fading it. */
    private fun setSessionOwner(target: ExoPlayer, owns: Boolean) {
        target.setAudioAttributes(audioAttributes, owns)
        target.setHandleAudioBecomingNoisy(owns)
    }

    /**
     * Moves the session onto the deck that already holds the next track: no seek, no re-buffer.
     * [HandoffKind.AUTO] is reported as the queue advancing by itself; [HandoffKind.SKIP] as a
     * seek-like Next so sleep-timer song counts are not burned.
     */
    private fun adoptPlayer(outgoing: ExoPlayer, incoming: ExoPlayer, kind: HandoffKind) {
        val controller = crossfade ?: return
        setSessionOwner(outgoing, owns = false)
        setSessionOwner(incoming, owns = true)
        outgoing.removeAnalyticsListener(PlaybackDiagnostics)
        outgoing.removeAnalyticsListener(outputListener)
        pipelineTracker?.let { outgoing.removeAnalyticsListener(it) }
        player = incoming
        spare = outgoing
        val held = activeFilter
        activeFilter = spareFilter
        spareFilter = held
        incoming.addAnalyticsListener(PlaybackDiagnostics)
        incoming.addAnalyticsListener(outputListener)
        pipelineTracker?.let { incoming.addAnalyticsListener(it) }
        incoming.pauseAtEndOfMediaItems = SleepTimer.songsLeft.value == 1
        facade?.switchTo(MixSessionPlayer(incoming, controller), kind)
        pipelineTracker?.follow()
        updateNormalization()
    }

    /**
     * Points both decks at the USB DAC when the listener prefers it, then publishes the route and
     * what Android will take on it. Nothing here bypasses the system USB driver: Android still
     * negotiates only the formats the DAC advertises.
     */
    private fun applyOutputRoute() {
        val manager = audioManager ?: return
        val preferred = preferredUsbDevice().takeIf { SettingsStore.get(this).settings.value.preferUsbDac }
        player?.setPreferredAudioDevice(preferred)
        spare?.setPreferredAudioDevice(preferred)
        val activeDevice = resolveActiveOutputDevice()
        val routeKind = resolveActiveRouteKind(activeDevice)
        val format = currentAudioInputFormat
        val sampleRate = format?.sampleRate?.takeIf { it > 0 }
        val channels = format?.channelCount?.takeIf { it > 0 } ?: 2
        val directSupport = sampleRate?.let { DirectAudioProbe.probeDirectSupport(manager, it, channels, activeDevice) }
            ?: DirectAudioProbe.DirectSupport.NONE
        AudioOutputStatus.publish(
            manager = manager,
            requestedPcmMode = requestedPcmMode(),
            preferred = activeDevice,
            floatEnabled = shouldEnableFloatOutput(),
            routeKind = routeKind,
            directSupport = directSupport,
            bluetoothTelemetry = if (routeKind == AudioRouting.Kind.BLUETOOTH) bluetoothTracker.telemetry.value else null,
            systemMixerRateHz = if (routeKind == AudioRouting.Kind.USB) USB_MIXER_RATE_HZ else null,
        )
        if (format != null) resolvePreferredOutputEncoding(format)
    }

    /**
     * The AudioTrack encoding for a decoded format on the route now in use. The phone speaker stays
     * at 16-bit; elsewhere [OutputNegotiator] weighs the setting against what the route advertises.
     * Called by the precision sink on the playback thread.
     */
    private fun resolvePreferredOutputEncoding(format: Format): PcmEncoding? {
        val manager = audioManager ?: return null
        val activeDevice = resolveActiveOutputDevice()
        val routeKind = resolveActiveRouteKind(activeDevice)
        if (routeKind == AudioRouting.Kind.PHONE) return PcmEncoding.PCM_16BIT
        val input = currentAudioInputFormat ?: format
        // No rate known means nothing is known yet: a guessed rate would be published as fact.
        val sampleRate = format.sampleRate.takeIf { it > 0 } ?: input.sampleRate.takeIf { it > 0 } ?: return null
        val channels = format.channelCount.takeIf { it > 0 } ?: input.channelCount.takeIf { it > 0 } ?: 2
        val bitDepth = bitsOf(input.pcmEncoding) ?: AudioPipeline.current.value.sourceBitDepth ?: bitsOf(format.pcmEncoding) ?: 16
        val encoding = input.sampleMimeType?.takeIf { it != MimeTypes.AUDIO_RAW } ?: format.sampleMimeType ?: MimeTypes.AUDIO_RAW
        val btTelemetry = if (routeKind == AudioRouting.Kind.BLUETOOTH) bluetoothTracker.telemetry.value else null
        val negotiation = OutputNegotiator.negotiate(
            source = SourceDescriptor(encoding = encoding, sampleRateHz = sampleRate, channelCount = channels, bitDepth = bitDepth),
            decoderName = AudioOutputStatus.current.value.decoderName,
            sampleRateHz = sampleRate,
            channelCount = channels,
            routeKind = routeKind,
            deviceName = activeDevice?.productName?.toString()?.ifBlank { null } ?: "System default",
            advertisedEncodings = activeDevice?.encodings?.toList().orEmpty(),
            advertisedSampleRates = activeDevice?.sampleRates?.toList().orEmpty(),
            requestedMode = requestedPcmMode(),
            directSupport = DirectAudioProbe.probeDirectSupport(manager, sampleRate, channels, activeDevice),
            bluetoothTelemetry = btTelemetry,
            delegateSupportsFloat = shouldEnableFloatOutput(),
            // Never: DefaultAudioSink converts every linear-PCM input to float or 16-bit, so there is no
            // packed 24-bit AudioTrack to be had through it, whatever the device advertises.
            delegateSupportsPcm24 = false,
            knownSystemMixerRateHz = if (routeKind == AudioRouting.Kind.USB) USB_MIXER_RATE_HZ else null,
        )
        AudioOutputStatus.publishNegotiation(negotiation)
        return negotiation.output.encoding
    }

    private fun bitsOf(pcmEncoding: Int): Int? = when (pcmEncoding) {
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> 24
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN, C.ENCODING_PCM_FLOAT -> 32
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> 16
        else -> null
    }

    private fun requestedPcmMode(): OutputPcmMode = OutputPcmMode.of(SettingsStore.get(this).settings.value.outputPcmMode)

    /**
     * Re-reads the route, and builds new decks when float output has to come on or off, or when
     * [rebuild] asks for them (the sinks decide bit-perfect output per format, so the playing track
     * only moves on or off it when it is configured again). Never mid-blend.
     */
    private fun requestOutputReconfiguration(rebuild: Boolean = false) {
        outputReconfigureJob?.cancel()
        outputReconfigureJob = effectsScope.launch {
            while (crossfade?.transitioning == true) delay(OUTPUT_RECONFIGURE_WAIT_MS)
            // Direct USB takes the DAC away from Android, which reports it as unplugged. That is the
            // stream starting, not the route changing, so the decks stay as they are.
            if (!rebuild && BitPerfectOutput.status.value.active) {
                applyOutputRoute()
                return@launch
            }
            val wantFloat = shouldEnableFloatOutput()
            if (wantFloat == configuredFloatOutput && !rebuild) applyOutputRoute() else rebuildPlayersForOutput(wantFloat)
        }
    }

    /**
     * Follows the bit-perfect settings and the DAC. Direct USB needs Android's permission to the
     * DAC, asked for when the mode is chosen and again whenever a DAC is attached; an answer, an
     * attach or a detach all send the playing track back to be routed again.
     */
    private fun startBitPerfect() {
        UsbDirectDevices.init(this)
        BitPerfectOutput.watch(this)
        // Android never sees a DAC that direct USB holds, so it cannot pause for it being pulled out
        // the way it does for headphones. Without this, the track would carry on from the speaker.
        BitPerfectOutput.onRouteLost = {
            effectsScope.launch { mediaSession?.player?.pause() }
        }
        UsbDirectDevices.onChanged = {
            effectsScope.launch {
                BitPerfectOutput.refreshReady(this@MeloPlaybackService)
                if (BitPerfectSettings.bitPerfectMode.value == BitPerfectMode.USB_DIRECT) {
                    UsbDirectDevices.requestPermission(this@MeloPlaybackService)
                    requestOutputReconfiguration(rebuild = true)
                }
            }
        }
        effectsScope.launch {
            SettingsStore.get(this@MeloPlaybackService).settings.collect { BitPerfectSettings.apply(it) }
        }
        effectsScope.launch {
            BitPerfectSettings.bitPerfectMode.collect { mode ->
                BitPerfectOutput.refreshReady(this@MeloPlaybackService)
                if (mode == BitPerfectMode.USB_DIRECT) UsbDirectDevices.requestPermission(this@MeloPlaybackService)
            }
        }
        effectsScope.launch {
            BitPerfectSettings.bitPerfectMode.drop(1).collect { requestOutputReconfiguration(rebuild = true) }
        }
        effectsScope.launch {
            BitPerfectSettings.usbAllowFixedVolume.drop(1).collect {
                if (BitPerfectSettings.bitPerfectMode.value == BitPerfectMode.USB_DIRECT) requestOutputReconfiguration(rebuild = true)
            }
        }
        effectsScope.launch {
            BitPerfectSettings.convertForLimitedDac.drop(1).collect {
                if (BitPerfectSettings.bitPerfectMode.value != BitPerfectMode.OFF) requestOutputReconfiguration(rebuild = true)
            }
        }
        effectsScope.launch {
            // While direct USB is open the DAC's own volume is the session's, for the volume keys and
            // the system's volume panel.
            DacVolume.level.collect { facade?.onDacVolumeChanged() }
        }
    }

    /**
     * Swaps both decks for ones built for the new output, without restarting the service. The
     * queue, track, position, repeat mode and play state carry over, and the session moves onto the
     * new deck before the old ones are released.
     */
    private fun rebuildPlayersForOutput(enableFloat: Boolean) {
        val oldActive = player ?: return
        val oldSpare = spare ?: return
        val factory = sources ?: return
        val items = List(oldActive.mediaItemCount) { oldActive.getMediaItemAt(it) }
        val index = oldActive.currentMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.coerceIn(0, (items.size - 1).coerceAtLeast(0)) ?: 0
        val position = oldActive.currentPosition.coerceAtLeast(0L)
        val playWhenReady = oldActive.playWhenReady
        val repeatMode = oldActive.repeatMode
        val parameters = oldActive.playbackParameters
        val pauseAtEnd = oldActive.pauseAtEndOfMediaItems

        oldActive.playWhenReady = false
        crossfade?.release()
        oldActive.removeAnalyticsListener(PlaybackDiagnostics)
        oldActive.removeAnalyticsListener(outputListener)
        pipelineTracker?.let { oldActive.removeAnalyticsListener(it) }

        configuredFloatOutput = enableFloat
        activeFilter = transitionFilterA
        spareFilter = transitionFilterB
        val newActive = buildPlayer(factory, transitionFilterA, loudnessA, ownsSession = true)
        val newSpare = buildPlayer(factory, transitionFilterB, loudnessB, ownsSession = false)
        newSpare.audioSessionId = newActive.audioSessionId
        player = newActive
        spare = newSpare
        applyPreload(SettingsStore.get(this).settings.value.preloadUpcomingTracks)
        newActive.repeatMode = repeatMode
        newActive.playbackParameters = parameters
        newActive.pauseAtEndOfMediaItems = pauseAtEnd
        if (items.isNotEmpty()) newActive.setMediaItems(items, index, position)
        newActive.addAnalyticsListener(PlaybackDiagnostics)
        newActive.addAnalyticsListener(outputListener)
        pipelineTracker?.let { newActive.addAnalyticsListener(it) }

        val controller = createCrossfadeController()
        crossfade = controller
        controller.start()
        facade?.switchTo(MixSessionPlayer(newActive, controller))
        EqualizerRuntime.setAudioSessionId(newActive.audioSessionId)
        pipelineTracker?.follow()
        updateNormalization()
        applyOutputRoute()
        if (items.isNotEmpty()) newActive.prepare()
        // The old focus owner lets go before the new one asks for it.
        oldActive.release()
        oldSpare.release()
        newActive.playWhenReady = playWhenReady
        android.util.Log.i("MeloOutput", "Output rebuilt for ${if (enableFloat) "PCM_FLOAT" else "PCM_16BIT"}")
    }

    private fun preferredUsbDevice(): AudioDeviceInfo? = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        ?.firstOrNull { AudioRouting.kindOf(it.type) == AudioRouting.Kind.USB }

    /** The device the audio is reaching: the USB DAC when preferred, otherwise Android's own order. */
    private fun resolveActiveOutputDevice(): AudioDeviceInfo? {
        val manager = audioManager ?: return null
        val infos = runCatching { manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull() ?: return null
        val preferred = preferredUsbDevice().takeIf { SettingsStore.get(this).settings.value.preferUsbDac }
        return preferred ?: AudioRouting.activeOf(infos, null)
    }

    private fun resolveActiveRouteKind(device: AudioDeviceInfo?): AudioRouting.Kind =
        device?.let { AudioRouting.kindOf(it.type) } ?: AudioRouting.Kind.PHONE

    /**
     * Whether the decks should open a float AudioTrack. With float off, Media3 reduces every input to
     * 16-bit, so on a route that takes it, "32-bit float" is the setting that keeps a hi-res source whole.
     */
    private fun shouldEnableFloatOutput(): Boolean {
        val activeDevice = resolveActiveOutputDevice()
        val routeKind = resolveActiveRouteKind(activeDevice)
        val advertisesFloat = activeDevice?.encodings?.contains(android.media.AudioFormat.ENCODING_PCM_FLOAT) == true
        val directFloat = audioManager?.let { DirectAudioProbe.probeDirectSupport(it, 48_000, 2, activeDevice).supportsFloat } ?: false
        return AudioOutputPolicy.shouldUseFloatOutput(
            requestedMode = requestedPcmMode(),
            routeKind = routeKind,
            advertisesPcmFloat = advertisesFloat || directFloat,
            bluetoothCodecBitDepth = bluetoothCodecBitDepth(routeKind),
        )
    }

    /** The negotiated Bluetooth bit depth, only when Android actually reported it. */
    private fun bluetoothCodecBitDepth(routeKind: AudioRouting.Kind): Int? {
        if (routeKind != AudioRouting.Kind.BLUETOOTH) return null
        val telemetry = bluetoothTracker.telemetry.value
        return telemetry.bitDepth.takeIf { telemetry.isConnected && telemetry.isAuthoritative }
    }

    private fun createCrossfadeController(): CrossfadeController {
        val tracks = requireNotNull(analyzer)
        val lyrics = `in`.melo.data.repository.LyricsRepository(this)
        return CrossfadeController(
            effectsScope,
            active = { requireNotNull(player) },
            standby = { requireNotNull(spare) },
            onHandoff = { outgoing, incoming, kind -> adoptPlayer(outgoing, incoming, kind) },
            analysisFor = { item -> tracks.analysisFor(item.mediaId) },
            requestAnalysis = { item, durationMs ->
                item.localConfiguration?.uri?.let { uri -> tracks.request(item.mediaId, uri, durationMs / 1000.0) }
            },
            // Session roles, not players: read fresh on every call, since the decks trade them at each handoff.
            filters = object : TransitionFilters {
                override fun incoming(lowPassHz: Float, highPassHz: Float) = activeFilter.setCutoffs(lowPassHz, highPassHz)
                override fun outgoing(lowPassHz: Float, highPassHz: Float) = spareFilter.setCutoffs(lowPassHz, highPassHz)
                override fun incomingLeadMs(): Long = activeFilter.leadUs / 1000
                override fun outgoingLeadMs(): Long = spareFilter.leadUs / 1000
                override fun incomingEcho(delaySeconds: Float, send: Float, dry: Float) = activeFilter.setEcho(delaySeconds, send, dry)
                override fun outgoingEcho(delaySeconds: Float, send: Float, dry: Float) = spareFilter.setEcho(delaySeconds, send, dry)
                override fun parkEchoes() {
                    transitionFilterA.parkEcho()
                    transitionFilterB.parkEcho()
                }
            },
            analysisRunningFor = { item -> tracks.isAnalysing(item.mediaId) },
            // Levelled on its own sink before it renders a frame.
            onArmIncoming = { item, nextId ->
                primeLoudness(item.mediaId)
                primeLoudness(nextId)
                spareLoudness().track(item.mediaId, nextId)
            },
            onBlendHeadroom = { trim ->
                loudnessA.setBlendTrim(trim)
                loudnessB.setBlendTrim(trim)
            },
            mixWaveform = { item, durationMs, from, to, bins ->
                item.localConfiguration?.uri?.let { uri -> tracks.mixWaveform(item.mediaId, uri, durationMs / 1000.0, from, to, bins) }
            },
            loopPortOf = { target ->
                when {
                    target === player -> activeFilter.loop
                    target === spare -> spareFilter.loop
                    else -> null
                }
            },
            loopRegion = { item, durationMs, from, to, rate ->
                item.localConfiguration?.uri?.let { uri -> tracks.loopRegion(item.mediaId, uri, durationMs / 1000.0, from, to, rate) }
            },
            // Lyrics already saved for the track: a loop is vouched instrumental by when its lines are sung.
            syncedLines = { item, _ ->
                kotlinx.coroutines.withTimeoutOrNull(LOOP_MIX_LYRICS_TIMEOUT_MS) {
                    lyrics.cached(item.mediaId)?.synced?.takeIf { it.isNotEmpty() }?.let { lines ->
                        lines.mapIndexed { i, line ->
                            `in`.melo.playback.smart.LoopMix.Line(line.time.toLong(),
                                lines.getOrNull(i + 1)?.time?.toLong(), line.line.isBlank())
                        }
                    }
                }
            },
            loudnessGain = { id -> loudnessGains[id] ?: 1f },
            onMixPositionJump = { wrapped -> (facade?.current as? MixSessionPlayer)?.announceMixPosition(wrapped) },
            skipWarmEnabled = { SettingsStore.get(this).settings.value.preloadUpcomingTracks },
            playsFromDevice = ::playsFromDevice,
        )
    }

    /** True when [item] plays without opening a stream: a device file, a download or a complete recent-cache copy. */
    private fun playsFromDevice(item: androidx.media3.common.MediaItem): Boolean {
        val uri = item.localConfiguration?.uri ?: return false
        if (`in`.melo.data.addons.AddonUris.parse(uri) != null) return false
        if (uri.scheme != YouTubeUris.SCHEME) return true
        // These play through an add-on stream even when YouTube's copy is cached.
        if (LosslessUpgrade.isMarked(uri)) return false
        if (`in`.melo.data.NetworkMonitor.online.value && `in`.melo.data.addons.AddonResolver.directStreamActive()) return false
        return runCatching { AudioCache.isAvailableOffline(this, item.mediaId) }.getOrDefault(false)
    }
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession
    override fun onTaskRemoved(rootIntent: Intent?) {
        val keepPlaying = SettingsStore.get(this).settings.value.keepPlayingInBackground
        if (!keepPlaying) mediaSession?.player?.pause()
        if (!keepPlaying || mediaSession?.player?.playWhenReady != true) stopSelf()
    }
    override fun onDestroy() {
        `in`.melo.data.MeloTelemetry.setPlaying(false)
        `in`.melo.widget.MediaWidgetSnapshot.load(this).takeIf { it.isPlaying }?.let { shown ->
            `in`.melo.widget.MediaWidgetSnapshot.save(this, shown.copy(isPlaying = false))
            `in`.melo.widget.MediaWidget.refresh(this)
        }
        behavior?.close(); behavior = null
        preloader?.close(); preloader = null
        recovery?.close(); recovery = null
        discord?.close(); discord = null
        scrobbling?.close(); scrobbling = null
        carLyrics?.close(); carLyrics = null
        upgrader?.close(); upgrader = null
        together?.stop(); together = null
        effectsScope.cancel()
        outputReconfigureJob = null
        audioManager?.unregisterAudioDeviceCallback(outputDeviceCallback)
        UsbDirectDevices.onChanged = null
        BitPerfectOutput.onRouteLost = null
        bluetoothTracker.stop()
        AudioOutputStatus.reset()
        EqualizerRuntime.setAudioSessionId(0)
        AudioPipeline.reset()
        crossfade?.release(); crossfade = null
        analyzer?.release(); analyzer = null
        mediaSession?.run { player.release(); release() }; mediaSession = null
        spare?.release(); spare = null
        player = null
        facade = null
        super.onDestroy()
    }

    internal class YouTubeChain(val recent: CacheDataSource.Factory, val kept: CacheDataSource.Factory)

    internal companion object {
        /** Downloads first, then the recent cache, then the network. Nothing is written to downloads while listening. */
        fun youTubeCacheChain(context: android.content.Context): YouTubeChain {
            val youtube = YouTubeDataSource.Factory(context)
            val flags = CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR
            val recent = CacheDataSource.Factory().setCache(AudioCache.cache(context)).setCacheKeyFactory(AudioCache.keys)
                .setUpstreamDataSourceFactory(youtube).setFlags(flags)
            val recentReader = CacheDataSource.Factory().setCache(AudioCache.cache(context)).setCacheKeyFactory(AudioCache.keys)
                .setUpstreamDataSourceFactory(youtube).setCacheWriteDataSinkFactory(null).setFlags(flags)
            val recentPlayback = RecentAudioDataSourceFactory(context, recent, recentReader)
            val kept = CacheDataSource.Factory().setCache(DownloadCenter.cache(context)).setCacheKeyFactory(AudioCache.keys)
                .setUpstreamDataSourceFactory(recentPlayback).setCacheWriteDataSinkFactory(null).setFlags(flags)
            return YouTubeChain(recent, kept)
        }
        private const val NEXT_TRACK_PRELOAD_US = 30_000_000L
        private const val SLEEP_FADE_MS = 8_000L
        private const val SLEEP_FADE_STEP_MS = 100L
        private const val SLEEP_CHECK_MS = 30_000L
        private const val LOOP_MIX_LYRICS_TIMEOUT_MS = 3_000L
        private const val OUTPUT_RECONFIGURE_WAIT_MS = 50L
        /** AudioFlinger's usual USB mixer rate, used where Android does not report one. */
        private const val USB_MIXER_RATE_HZ = 48_000
    }
}
