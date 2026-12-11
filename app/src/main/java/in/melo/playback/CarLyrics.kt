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
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import `in`.melo.data.lyrics.LyricsTranslation
import `in`.melo.data.model.Lyrics
import `in`.melo.data.model.SyncedLine
import `in`.melo.data.model.toSong
import `in`.melo.data.preferences.AppSettings
import `in`.melo.data.preferences.SettingsStore
import `in`.melo.data.preferences.lyricsProviderList
import `in`.melo.data.repository.LyricsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Lyrics on a car's screen. While Android Auto or Android Automotive shows Melo and the setting is
 * on, the now-playing card's title becomes the line being sung, and its artist line the line's
 * translation (automatic translation on, or one the lyrics carry) or else the next line. Before the
 * first line, between verses and for a song without line-timed lyrics, the card shows the track.
 *
 * A media app cannot draw on the car's screen, but the car redraws the card whenever the session's
 * metadata changes, so setting [StableSessionPlayer.lyricOverlay] line by line moves it with the song.
 * Main thread only, like the player.
 */
internal class CarLyrics(
    private val context: Context,
    private val player: StableSessionPlayer,
    private val scope: CoroutineScope,
) {
    private data class Config(val active: Boolean, val translateTo: String?)

    private class Loaded(
        val mediaId: String,
        val lines: List<SyncedLine>,
        /** Automatic translations, index for index with [lines]; null when not asked for or unavailable. */
        val translations: List<String?>?,
        val offsetMs: Long,
        /** The lyrics as loaded, which the translation is asked from. */
        val source: Lyrics,
    )

    private val settings = SettingsStore.get(context).settings
    private val repository by lazy { LyricsRepository(context) }
    private val uiPrefs = context.getSharedPreferences(UI_PREFERENCES, Context.MODE_PRIVATE)
    private val carConnected = MutableStateFlow(false)
    private var config = Config(active = false, translateTo = null)
    private var loadedKey: String? = null
    private var loaded: Loaded? = null
    private var loadJob: Job? = null
    private var ticker: Job? = null
    private var configJob: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // The overlay's own metadata change is not among these, so setting it never loops back here.
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
                )
            ) refresh()
        }
    }

    /** Android Auto or Android Automotive connected to, or left, the session. */
    fun setCarConnected(connected: Boolean) {
        carConnected.value = connected
    }

    fun start() {
        player.addListener(listener)
        configJob = scope.launch {
            combine(carConnected, settings) { car, s ->
                Config(active = car && s.carLyrics, translateTo = if (s.autoTranslateLyrics) translationTarget(s) else null)
            }.distinctUntilChanged().collect {
                config = it
                refresh()
            }
        }
    }

    fun close() {
        configJob?.cancel()
        player.removeListener(listener)
        clear()
    }

    private fun refresh() {
        val item = player.currentMediaItem
        if (!config.active || item == null) {
            clear()
            return
        }
        val key = "${item.mediaId}|${config.translateTo}"
        if (key != loadedKey) {
            loadedKey = key
            loaded = null
            player.lyricOverlay = null
            loadJob?.cancel()
            val translateTo = config.translateTo
            loadJob = scope.launch {
                // The lines go up as soon as they are known; their translations follow when they arrive.
                val lyrics = load(item) ?: return@launch
                loaded = lyrics
                follow()
                if (translateTo == null) return@launch
                val translations = translate(lyrics, translateTo) ?: return@launch
                loaded = Loaded(lyrics.mediaId, lyrics.lines, translations, lyrics.offsetMs, lyrics.source)
                follow()
            }
        }
        follow()
    }

    private fun clear() {
        loadJob?.cancel()
        ticker?.cancel()
        loadedKey = null
        loaded = null
        player.lyricOverlay = null
    }

    /** Keeps the card on the line being sung for as long as the song plays. */
    private fun follow() {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) delay(show() ?: break)
        }
    }

    /** Puts the line at the player's position on the card; how long until the next one, or null when none will come by itself. */
    private fun show(): Long? {
        val lyrics = loaded
        val item = player.currentMediaItem
        if (lyrics == null || item == null || item.mediaId != lyrics.mediaId) {
            player.lyricOverlay = null
            return null
        }
        val position = player.currentPosition + lyrics.offsetMs
        val index = lyrics.lines.indexOfLast { it.time <= position }
        val line = lyrics.lines.getOrNull(index)?.line?.trim()
        player.lyricOverlay = if (line.isNullOrEmpty()) null
        else StableSessionPlayer.LyricOverlay(lyrics.mediaId, line, secondLine(lyrics, index, item))
        if (!player.isPlaying) return null
        val next = lyrics.lines.getOrNull(index + 1)?.time ?: return null
        val speed = player.playbackParameters.speed.coerceAtLeast(MIN_SPEED)
        // Woken at the next line, or within a second, so a crossfade or a seek the player did not
        // report still catches up.
        return ((next - position) / speed).toLong().coerceIn(MIN_WAIT_MS, MAX_WAIT_MS)
    }

    /** The translation of line [index], else the next line with words in it, else the track's title. */
    private fun secondLine(lyrics: Loaded, index: Int, item: MediaItem): String =
        lyrics.translations?.getOrNull(index)?.trim()?.takeIf(String::isNotEmpty)
            ?: lyrics.lines[index].translation?.trim()?.takeIf(String::isNotEmpty)
            ?: lyrics.lines.drop(index + 1).firstOrNull { it.line.isNotBlank() }?.line?.trim()
            ?: item.mediaMetadata.title?.toString().orEmpty()

    /** The track's line-timed lyrics, saved or fetched the way the lyrics screen does. */
    private suspend fun load(item: MediaItem): Loaded? = guarded {
        val lyrics = repository.cached(item.mediaId)
            ?: repository.find(musicOf(item).toSong(), AutoBridge.lyricsSource?.invoke(), settings.value.lyricsProviderList())
        lyrics?.synced?.takeIf(List<SyncedLine>::isNotEmpty)?.let { lines ->
            Loaded(item.mediaId, lines, null, uiPrefs.getInt(KEY_LYRICS_OFFSET + item.mediaId, 0).toLong(), lyrics)
        }
    }

    /** [lyrics] translated into [target]; null when the translation is unavailable. */
    private suspend fun translate(lyrics: Loaded, target: String): List<String?>? = guarded {
        // The same lines and target as the lyrics screen, so either one's translation is the other's cache.
        (LyricsTranslation.translate(lyrics.mediaId, LyricsTranslation.sourceLines(lyrics.source), target)
            as? LyricsTranslation.Result.Translated)?.lines
    }

    private inline fun <T> guarded(block: () -> T?): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        Log.w(TAG, "lyrics for the car failed", error)
        null
    }

    /** The language the lyrics screen translates into: the one chosen, else the app's. */
    private fun translationTarget(settings: AppSettings): String = settings.lyricsTranslationLanguage.ifBlank {
        val locale = if (settings.language == AppSettings.LANGUAGE_SYSTEM) context.resources.configuration.locales[0]
        else Locale.forLanguageTag(settings.language)
        LyricsTranslation.appTarget(locale)
    }

    private companion object {
        const val TAG = "CarLyrics"
        /** Where the lyrics screen keeps each song's sync offset, under [KEY_LYRICS_OFFSET] and the song's id. */
        const val UI_PREFERENCES = "ui_settings"
        const val KEY_LYRICS_OFFSET = "lyrics_offset_"
        const val MIN_WAIT_MS = 50L
        const val MAX_WAIT_MS = 1_000L
        const val MIN_SPEED = 0.1f
    }
}
