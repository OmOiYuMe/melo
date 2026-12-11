/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.playback

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService.LibraryParams
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import `in`.melo.R
import `in`.melo.data.CatalogStore
import `in`.melo.data.ListeningHistoryStore
import `in`.melo.data.LocalPlaylistStore
import `in`.melo.data.Music
import `in`.melo.data.MusicKind
import `in`.melo.data.PendingFavorites
import `in`.melo.data.decodePins
import `in`.melo.data.encodePins
import `in`.melo.data.isLocalPlaylist
import `in`.melo.data.isLocalTrack
import `in`.melo.data.youtube.YTM_ALBUM_PREFIX
import `in`.melo.data.youtube.YTM_ARTIST_PREFIX
import `in`.melo.data.youtube.YTM_PLAYLIST_PREFIX
import `in`.melo.data.youtube.isYouTubeTrack
import `in`.melo.data.youtube.youTubeVideoId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * What the app lends Android Auto while it runs: complete playlists, its likes, its shuffle and
 * its radio, done the way the app does them. Without it the car works from what is kept on the device.
 */
object AutoBridge {
    @Volatile var tracksOf: (suspend (Music) -> List<Music>)? = null
    @Volatile var isFavorite: ((String) -> Boolean)? = null
    @Volatile var toggleFavorite: ((Music) -> Unit)? = null
    @Volatile var shuffle: (() -> Unit)? = null
    @Volatile var startRadio: (() -> Unit)? = null
    /** The signed-in Spotify account's lyrics, which the car's lyrics ask first as the lyrics screen does. */
    @Volatile var lyricsSource: (() -> `in`.melo.data.SpotifyLyricsSource?)? = null
    private val mutableRevision = MutableStateFlow(0)
    /** Moves when a like or shuffle changes in the app, so the car's buttons show it. */
    val revision: StateFlow<Int> = mutableRevision.asStateFlow()
    fun changed() = mutableRevision.update { it + 1 }
}

/**
 * Melo in the car: four tabs (Home, Liked Songs, Playlists, Library), search with songs, albums,
 * artists and playlists, and Like, Shuffle, Repeat and Start Radio beside the playback controls.
 * Every list can come from what is kept on the device, so the car has something to show before
 * the phone's app was ever opened.
 */
internal class AutoLibrary(private val context: Context, private val scope: CoroutineScope) : MediaLibrarySession.Callback {
    private val history by lazy { ListeningHistoryStore(context).also { it.load() } }
    private val catalog by lazy { CatalogStore(context) }
    private val preferences by lazy { context.getSharedPreferences("music_library", 0) }
    /** The lists last shown, so a tap plays the list it was made in. */
    private val shown = ConcurrentHashMap<String, List<Music>>()
    private val searches = ConcurrentHashMap<String, Found>()
    /** Albums, artists and playlists shown anywhere, so opening one knows what it is. */
    private val known = ConcurrentHashMap<String, Music>()
    private var session: MediaLibrarySession? = null
    private var shownButtons: String? = null

    private class Found(val tracks: List<Music>, val collections: List<Music>)

    /** Starts keeping the car's buttons in step with the player and the app. */
    fun attach(session: MediaLibrarySession) {
        this.session = session
        // Previous and Next keep their places; Melo's buttons go beside them.
        session.setSessionExtras(Bundle().apply {
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_PREV, true)
            putBoolean(MediaConstants.EXTRAS_KEY_SLOT_RESERVATION_SEEK_TO_NEXT, true)
        })
        session.player.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_TIMELINE_CHANGED))
                    refreshButtons()
            }
        })
        scope.launch { AutoBridge.revision.collect { refreshButtons() } }
    }

    private fun refreshButtons() {
        val session = session ?: return
        val buttons = buttons(session.player)
        val key = buttons.joinToString { "${it.sessionCommand?.customAction}:${it.icon}" }
        if (key == shownButtons) return
        shownButtons = key
        session.setMediaButtonPreferences(buttons)
    }

    /** Melo itself, the system's own controllers, and Android Auto on the phone or in the car. */
    override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
        if (!(controller.packageName == context.packageName || controller.isTrusted || session.isMediaNotificationController(controller) ||
                session.isAutoCompanionController(controller) || session.isAutomotiveController(controller)))
            return MediaSession.ConnectionResult.reject()
        val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().apply {
            CAR_COMMANDS.forEach { add(SessionCommand(it, Bundle.EMPTY)) }
        }.build()
        return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
            .setAvailableSessionCommands(commands)
            .setMediaButtonPreferences(buttons(session.player))
            .build()
    }

    /** Told whether a car shows Melo, as Android Auto and Android Automotive connect and leave. Main thread. */
    var onCarPresence: ((Boolean) -> Unit)? = null
    private val cars = mutableSetOf<MediaSession.ControllerInfo>()

    override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if ((session.isAutoCompanionController(controller) || session.isAutomotiveController(controller)) && cars.add(controller))
            onCarPresence?.invoke(true)
    }

    override fun onDisconnected(session: MediaSession, controller: MediaSession.ControllerInfo) {
        if (cars.remove(controller)) onCarPresence?.invoke(cars.isNotEmpty())
    }

    override fun onCustomCommand(
        session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle,
    ): ListenableFuture<SessionResult> {
        val player = session.player
        when (customCommand.customAction) {
            COMMAND_LIKE -> toggleLike(player)
            COMMAND_SHUFFLE -> AutoBridge.shuffle?.invoke() ?: CarQueue.toggleShuffle(context, player)
            COMMAND_RADIO -> startRadio(player)
            COMMAND_REPEAT -> player.repeatMode = when (player.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            else -> return super.onCustomCommand(session, controller, customCommand, args)
        }
        refreshButtons()
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
    }

    /** Like, Shuffle, Repeat and Start Radio, each showing its state, in SF Symbols. */
    private fun buttons(player: Player): List<CommandButton> {
        val track = player.currentMediaItem?.let(::musicOf)
        val buttons = ArrayList<CommandButton>(4)
        if (track != null && canLike(track)) {
            val liked = isLiked(track)
            buttons += button(COMMAND_LIKE, if (liked) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED,
                if (liked) R.drawable.ic_car_liked else R.drawable.ic_car_like,
                if (liked) R.string.player_remove_from_liked else R.string.car_like)
        }
        val shuffled = CarQueue.shuffleOn(context)
        buttons += button(COMMAND_SHUFFLE, if (shuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF,
            if (shuffled) R.drawable.ic_car_shuffle else R.drawable.ic_car_shuffle_off,
            if (shuffled) R.string.car_shuffle_on else R.string.car_shuffle_off)
        when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> buttons += button(COMMAND_REPEAT, CommandButton.ICON_REPEAT_ONE, R.drawable.ic_car_repeat_one, R.string.car_repeat_one)
            Player.REPEAT_MODE_ALL -> buttons += button(COMMAND_REPEAT, CommandButton.ICON_REPEAT_ALL, R.drawable.ic_car_repeat, R.string.car_repeat_all)
            else -> buttons += button(COMMAND_REPEAT, CommandButton.ICON_REPEAT_OFF, R.drawable.ic_car_repeat_off, R.string.car_repeat_off)
        }
        if (track != null && !track.isLocalTrack) buttons += button(COMMAND_RADIO, CommandButton.ICON_RADIO, R.drawable.ic_car_radio, R.string.car_start_radio)
        return buttons
    }

    private fun button(action: String, icon: Int, drawable: Int, name: Int) = CommandButton.Builder(icon)
        .setSessionCommand(SessionCommand(action, Bundle.EMPTY))
        .setCustomIconResId(drawable)
        .setDisplayName(context.getString(name))
        .build()

    /** YouTube Music, device files and Spotify tracks; heart stays visible with the phone UI closed. */
    private fun canLike(track: Music) = track.isYouTubeTrack || track.isLocalTrack ||
        track.id.startsWith("spotify:track:")

    private fun isLiked(track: Music): Boolean {
        AutoBridge.isFavorite?.invoke(track.id)?.let { return it }
        if (track.id.startsWith("spotify:track:")) {
            val baseline = library()?.savedTrackUris?.contains(track.id) == true
            return PendingFavorites.effectiveSaved(preferences, track.id, baseline)
        }
        return deviceLikes().any { it.id == track.id }
    }

    private fun deviceLikes() = decodePins(preferences.getString(KEY_LIKES, null))

    private fun toggleLike(player: Player) {
        val track = player.currentMediaItem?.let(::musicOf) ?: return
        if (!canLike(track)) return
        AutoBridge.toggleFavorite?.let { toggle -> toggle(track); return }
        if (track.id.startsWith("spotify:track:")) {
            // Same pending queue MeloModel flushes to Spotify when the app opens.
            PendingFavorites.toggle(preferences, track, currentlySaved = isLiked(track))
            refreshButtons()
            return
        }
        // YouTube Music / local: kept on the device, and YouTube Music hears of it when signed in.
        val likes = deviceLikes()
        val liked = likes.none { it.id == track.id }
        val next = if (liked) listOf(if (track.isLocalTrack) track else track.copy(mediaUri = null)) + likes else likes.filterNot { it.id == track.id }
        preferences.edit().putString(KEY_LIKES, encodePins(next)).apply()
        refreshButtons()
        val videoId = track.youTubeVideoId ?: return
        if (!`in`.melo.data.youtube.YouTubeAccount.signedIn) return
        scope.launch(Dispatchers.IO) { runCatching { `in`.melo.data.youtube.YouTubeLibrary.like(videoId, liked) } }
    }

    /** The songs after the current one become its radio; the current song plays on. */
    private fun startRadio(player: Player) {
        AutoBridge.startRadio?.let { start -> start(); return }
        val seed = player.currentMediaItem?.let(::musicOf) ?: return
        if (seed.isLocalTrack) return
        scope.launch {
            val radio = withContext(Dispatchers.IO) { runCatching { radioOf(seed) }.getOrNull() }
            if (!radio.isNullOrEmpty()) CarQueue.replaceUpNext(context, player, seed.id, radio)
        }
    }

    private fun radioOf(seed: Music): List<Music> {
        val videoId = seed.youTubeVideoId ?: `in`.melo.data.youtube.TrackMatcher.resolve(`in`.melo.data.youtube.MatchQuery(
            key = seed.id, title = seed.title, artists = seed.subtitle, durationMs = seed.durationMs, album = seed.album,
        )) ?: return emptyList()
        return `in`.melo.data.youtube.YouTubeMusic.watchQueue("RDAMVM$videoId", videoId, limit = 50)
            .filterNot { it.id == seed.id || it.youTubeVideoId == videoId }
    }

    /** The car's play button with nothing loaded: what was playing when Melo last stopped. */
    override fun onPlaybackResumption(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
        val snapshot = LastQueue.load(context)
        if (snapshot == null) {
            val (queue, start) = autoQueue(context, recents(), 0)
            MediaSession.MediaItemsWithStartPosition(queue, start, 0L)
        } else {
            val (queue, start) = autoQueue(context, snapshot.entries.map { it.track }, snapshot.index, reorder = false)
            MediaSession.MediaItemsWithStartPosition(queue, start, snapshot.positionMs)
        }
    }

    override fun onGetLibraryRoot(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val recent = params?.isRecent == true
        val extras = styleExtras(grid = false).apply { putBoolean(SEARCH_SUPPORTED, true) }
        val root = folder(if (recent) RECENTS else ROOT, context.getString(R.string.app_name), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
        return Futures.immediateFuture(LibraryResult.ofItem(root, LibraryParams.Builder().setExtras(extras).build()))
    }

    override fun onGetChildren(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
        page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val items = children(parentId)
        val grid = parentId == HOME || parentId == PLAYLISTS || parentId == ALBUMS || parentId == ARTISTS
        LibraryResult.ofItemList(ImmutableList.copyOf(page(items, page, pageSize)), LibraryParams.Builder().setExtras(styleExtras(grid)).build())
    }

    override fun onGetItem(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
    ): ListenableFuture<LibraryResult<MediaItem>> = future {
        val item = when {
            mediaId == ROOT -> folder(ROOT, context.getString(R.string.app_name), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            mediaId.startsWith(COLLECTION_PREFIX) -> mediaId.removePrefix(COLLECTION_PREFIX).let { id -> collectionItem(known[id] ?: guess(id)) }
            else -> (tabs() + libraryFolders()).firstOrNull { it.mediaId == mediaId } ?: decodeTrackId(mediaId)?.let { (parent, id) ->
                (shown[parent] ?: tracksOf(parent)).firstOrNull { it.id == id }?.let { trackItem(parent, it) }
            }
        }
        if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_BAD_VALUE)
    }

    override fun onSearch(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<Void>> = future {
        val found = search(query)
        searches[query] = found
        session.notifySearchResultChanged(browser, query, found.tracks.size + found.collections.size, params)
        LibraryResult.ofVoid()
    }

    override fun onGetSearchResult(
        session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
        page: Int, pageSize: Int, params: LibraryParams?,
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val found = searches[query] ?: search(query).also { searches[query] = it }
        val parent = SEARCH_PREFIX + query
        shown[parent] = found.tracks
        val songs = context.getString(R.string.library_tab_songs)
        val items = found.tracks.map { trackItem(parent, it, group = songs) } +
            found.collections.map { collectionItem(it, group = context.getString(groupOf(it.kind)), single = true) }
        LibraryResult.ofItemList(ImmutableList.copyOf(page(items, page, pageSize)), LibraryParams.Builder().setExtras(styleExtras(grid = true)).build())
    }

    /**
     * A tapped track plays the list it was shown in, from that track. A voice request ("play …
     * on Melo") arrives as a search query and plays the songs the search finds.
     */
    override fun onSetMediaItems(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        startIndex: Int, startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
        // Melo's own queue already carries its addresses: it plays exactly as sent, at once, so the
        // prepare and play that follow it find it in place.
        if (mediaItems.isNotEmpty() && mediaItems.all { it.localConfiguration != null }) {
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex, startPositionMs))
        }
        return carItems(mediaItems, startIndex, startPositionMs)
    }

    private fun carItems(
        mediaItems: List<MediaItem>, startIndex: Int, startPositionMs: Long,
    ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
        val first = mediaItems.firstOrNull()
        val query = first?.requestMetadata?.searchQuery
        val (tracks, index) = when {
            query != null -> (if (query.isBlank()) recents() else search(query).tracks) to 0
            first != null && mediaItems.size == 1 && first.mediaId.startsWith(SHUFFLE_PLAY_PREFIX) -> {
                val parent = first.mediaId.removePrefix(SHUFFLE_PLAY_PREFIX)
                val list = shown[parent] ?: tracksOf(parent)
                CarQueue.ensureShuffleOn(context)
                val at = list.indices.randomOrNull() ?: 0
                list to at
            }
            first != null && mediaItems.size == 1 -> decodeTrackId(first.mediaId)?.let { (parent, id) ->
                val list = shown[parent] ?: tracksOf(parent)
                list to list.indexOfFirst { it.id == id }.coerceAtLeast(0)
            } ?: (tracksOf(first.mediaId) to 0)
            else -> mediaItems.mapNotNull { item -> decodeTrackId(item.mediaId)?.let { (parent, id) -> shown[parent]?.firstOrNull { it.id == id } } } to
                startIndex.coerceAtLeast(0)
        }
        val (queue, start) = autoQueue(context, tracks, index)
        MediaSession.MediaItemsWithStartPosition(queue, start, if (query != null) 0L else startPositionMs.coerceAtLeast(0L))
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
    ): ListenableFuture<MutableList<MediaItem>> = future {
        mediaItems.flatMap { item ->
            // Items that already carry an address are the app's own and pass through as they are.
            if (item.localConfiguration != null) return@flatMap listOf(item)
            val query = item.requestMetadata.searchQuery
            val tracks = when {
                query != null -> search(query).tracks.take(1)
                item.mediaId.startsWith(SHUFFLE_PLAY_PREFIX) -> {
                    val parent = item.mediaId.removePrefix(SHUFFLE_PLAY_PREFIX)
                    CarQueue.ensureShuffleOn(context)
                    val list = shown[parent] ?: tracksOf(parent)
                    if (list.isEmpty()) emptyList() else listOf(list.random())
                }
                else -> decodeTrackId(item.mediaId)?.let { (parent, id) -> (shown[parent] ?: tracksOf(parent)).filter { it.id == id } }
                    ?: tracksOf(item.mediaId)
            }
            tracks.map { playableItem(context, it) }
        }.toMutableList()
    }

    private suspend fun children(parentId: String): List<MediaItem> = when (parentId) {
        ROOT -> tabs()
        HOME -> home()
        LIBRARY -> libraryFolders()
        PLAYLISTS -> playlists().map { collectionItem(it) }.ifEmpty { listOf(note(R.string.auto_empty_playlists)) }
        ALBUMS -> library()?.albums.orEmpty().map { collectionItem(it) }.ifEmpty { listOf(note(R.string.auto_empty_albums)) }
        ARTISTS -> library()?.artists.orEmpty().map { collectionItem(it) }.ifEmpty { listOf(note(R.string.auto_empty_artists)) }
        else -> {
            val downloaded = downloadedIds()
            val tracks = tracksOf(parentId).also { shown[parentId] = it }
            if (tracks.isEmpty()) {
                listOf(note(if (parentId == DOWNLOADS) R.string.auto_empty_downloads else R.string.auto_empty_list))
            } else {
                val songs = tracks.map { trackItem(parentId, it, downloaded = it.id in downloaded) }
                // Spotify-style row at the top of an opened playlist / album / artist / liked list.
                if (parentId.startsWith(COLLECTION_PREFIX) || parentId == LIKED) {
                    listOf(shufflePlayItem(parentId)) + songs
                } else {
                    songs
                }
            }
        }
    }

    /** The tabs along the top of the car's screen. */
    private fun tabs(): List<MediaItem> = listOf(
        folder(HOME, context.getString(R.string.nav_bar_home), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, icon = R.drawable.ic_car_home),
        folder(LIKED, context.getString(R.string.liked_title), MediaMetadata.MEDIA_TYPE_PLAYLIST, icon = R.drawable.ic_car_liked),
        folder(PLAYLISTS, context.getString(R.string.library_tab_playlists), MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS, icon = R.drawable.ic_car_playlists),
        folder(LIBRARY, context.getString(R.string.nav_bar_library), MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, icon = R.drawable.ic_car_library),
    )

    private fun libraryFolders(): List<MediaItem> = listOf(
        folder(RECENTS, context.getString(R.string.home_recent), MediaMetadata.MEDIA_TYPE_PLAYLIST, playable = true, icon = R.drawable.ic_car_recent),
        folder(ALBUMS, context.getString(R.string.library_tab_albums), MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, icon = R.drawable.ic_car_albums),
        folder(ARTISTS, context.getString(R.string.library_tab_artists), MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS, icon = R.drawable.ic_car_artists),
        folder(DOWNLOADS, context.getString(R.string.library_tab_downloads), MediaMetadata.MEDIA_TYPE_PLAYLIST, playable = true, icon = R.drawable.ic_car_downloads),
    )

    /** Home as the app shows it: what was just played, then the shelves of the last home feed. */
    private fun home(): List<MediaItem> {
        val downloaded = downloadedIds()
        val recentTitle = context.getString(R.string.home_recent)
        val recent = recents().also { shown[RECENTS] = it }.take(HOME_RECENTS)
            .map { trackItem(RECENTS, it, group = recentTitle, downloaded = it.id in downloaded) }
        val shelves = homeShelves().flatMapIndexed { index, (title, items) ->
            val parent = HOME_SHELF_PREFIX + index
            shown[parent] = items.filter { it.kind == MusicKind.Track }
            items.map { item ->
                if (item.kind == MusicKind.Track) trackItem(parent, item, group = title, downloaded = item.id in downloaded)
                else collectionItem(item, group = title, single = true)
            }
        }
        return (recent + shelves).ifEmpty { listOf(note(R.string.auto_empty_home)) }
    }

    /** The home feed the app last kept on the device, a few items per shelf. */
    private fun homeShelves(): List<Pair<String, List<Music>>> = runCatching {
        val json = org.json.JSONObject(preferences.getString(KEY_HOME_FEED, null) ?: return emptyList())
        if (json.optInt("version") != 1) return emptyList()
        val shelves = json.optJSONArray("shelves") ?: return emptyList()
        (0 until shelves.length()).mapNotNull { index ->
            val shelf = shelves.optJSONObject(index) ?: return@mapNotNull null
            val rows = shelf.optJSONArray("items") ?: return@mapNotNull null
            val items = (0 until rows.length()).mapNotNull { at ->
                val row = rows.optJSONObject(at) ?: return@mapNotNull null
                val kind = MusicKind.entries.firstOrNull { it.name == row.optString("kind") } ?: return@mapNotNull null
                if (kind != MusicKind.Track && kind != MusicKind.Album && kind != MusicKind.Playlist && kind != MusicKind.Artist) return@mapNotNull null
                Music(
                    id = row.optString("id"), title = row.optString("title"),
                    subtitle = `in`.melo.data.mendSavedSubtitle(row.optString("subtitle"), kind), kind = kind,
                    imageUrl = row.optString("image").takeIf(String::isNotBlank), durationMs = row.optInt("duration"),
                    album = row.optString("album"), note = row.optString("note"),
                ).takeIf { it.id.isNotBlank() && it.title.isNotBlank() }
            }.take(HOME_SHELF_ITEMS)
            shelf.optString("title").takeIf { it.isNotBlank() && items.isNotEmpty() }?.let { it to items }
        }.take(HOME_SHELVES)
    }.getOrDefault(emptyList())

    /** The tracks of a folder, a shelf, or a playlist, album or artist. */
    private suspend fun tracksOf(parentId: String): List<Music> = when {
        parentId == RECENTS -> recents()
        parentId == LIKED -> liked()
        parentId == DOWNLOADS -> downloads()
        parentId.startsWith(HOME_SHELF_PREFIX) -> homeShelves().getOrNull(parentId.removePrefix(HOME_SHELF_PREFIX).toIntOrNull() ?: -1)?.second.orEmpty()
        parentId.startsWith(SEARCH_PREFIX) -> searches[parentId.removePrefix(SEARCH_PREFIX)]?.tracks.orEmpty()
        parentId.startsWith(COLLECTION_PREFIX) -> collectionTracks(parentId.removePrefix(COLLECTION_PREFIX))
        else -> emptyList()
    }.filter { it.kind == MusicKind.Track }

    private fun recents(): List<Music> = history.entries.value.asSequence().map { it.track }.distinctBy { it.id }.take(LIST_LIMIT).toList()

    /** The songs liked in Melo and the Spotify library's saved tracks, most recent first. */
    private fun liked(): List<Music> = (deviceLikes() + library()?.savedTracks.orEmpty()).distinctBy { it.id }

    private fun downloads(): List<Music> {
        DownloadCenter.manager(context)
        return DownloadCenter.downloads.value.values.filter { it.isComplete }.map { it.track }
    }

    private fun downloadedIds(): Set<String> = runCatching { downloads().mapTo(HashSet(), Music::id) }.getOrDefault(emptySet())

    @Volatile private var cachedLibrary: Pair<Pair<Long, Long>, `in`.melo.data.HomeLibrary?>? = null

    /** Read once per saved version: a large library takes a while to read, and every folder asks for it. */
    private fun library(): `in`.melo.data.HomeLibrary? {
        val version = catalog.libraryVersion()
        cachedLibrary?.takeIf { it.first == version }?.let { return it.second }
        return runCatching { catalog.loadLibrary() }.getOrNull().also { cachedLibrary = version to it }
    }

    private fun playlists(): List<Music> =
        LocalPlaylistStore(context).playlists.value.map { it.asMusic() } + library()?.playlists.orEmpty()

    /** What a collection is when only its id is known, from the id's own form. */
    private fun guess(id: String): Music {
        val library = library()
        (playlists() + library?.albums.orEmpty() + library?.artists.orEmpty()).firstOrNull { it.id == id }?.let { return it }
        val kind = when {
            id.startsWith(YTM_ALBUM_PREFIX) || id.startsWith("spotify:album:") -> MusicKind.Album
            id.startsWith(YTM_ARTIST_PREFIX) || id.startsWith("spotify:artist:") -> MusicKind.Artist
            else -> MusicKind.Playlist
        }
        return Music(id, "", "", kind)
    }

    private suspend fun collectionTracks(id: String): List<Music> {
        if (id.isLocalPlaylistId()) return LocalPlaylistStore(context).get(id)?.tracks.orEmpty()
        val item = known[id] ?: guess(id)
        // The app loads a list completely, as its own pages do.
        AutoBridge.tracksOf?.let { load -> withTimeoutOrNull(LOAD_TIMEOUT_MS) { runCatching { load(item) }.getOrNull() } }
            ?.takeIf { it.isNotEmpty() }?.let { return it }
        runCatching { catalog.loadDetail(id)?.tracks }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { return it }
        // Neither: YouTube Music's own page for it.
        return withTimeoutOrNull(LOAD_TIMEOUT_MS) {
            runCatching {
                when {
                    id.startsWith(YTM_PLAYLIST_PREFIX) -> `in`.melo.data.youtube.YouTubeMusic.playlist(id.removePrefix(YTM_PLAYLIST_PREFIX)).tracks
                    id.startsWith(YTM_ALBUM_PREFIX) -> `in`.melo.data.youtube.YouTubePages.album(id.removePrefix(YTM_ALBUM_PREFIX)).tracks
                    id.startsWith(YTM_ARTIST_PREFIX) -> `in`.melo.data.youtube.YouTubePages.artist(id.removePrefix(YTM_ARTIST_PREFIX)).tracks
                    else -> null
                }
            }.getOrNull()
        }.orEmpty()
    }

    /** Songs, then albums, artists and playlists; offline, what the device already knows by that name. */
    private suspend fun search(query: String): Found {
        val text = query.trim()
        if (text.length < 2) return Found(emptyList(), emptyList())
        val online = withTimeoutOrNull(LOAD_TIMEOUT_MS) { runCatching { `in`.melo.data.youtube.YouTubePages.searchAll(text) }.getOrNull() }.orEmpty()
        val songs = online.filter { it.kind == MusicKind.Track }.ifEmpty {
            withTimeoutOrNull(LOAD_TIMEOUT_MS) { runCatching { `in`.melo.data.youtube.YouTubeMusic.search(text).tracks }.getOrNull() }.orEmpty()
        }
        val collections = listOf(MusicKind.Album, MusicKind.Artist, MusicKind.Playlist)
            .flatMap { kind -> online.filter { it.kind == kind }.take(SEARCH_COLLECTIONS) }
        if (songs.isNotEmpty() || collections.isNotEmpty()) return Found(songs.take(SEARCH_SONGS), collections)
        val wanted = text.lowercase()
        fun Music.matches() = title.lowercase().contains(wanted) || subtitle.lowercase().contains(wanted)
        val library = library()
        return Found(
            (recents() + liked() + downloads()).distinctBy { it.id }.filter { it.matches() },
            (library?.albums.orEmpty() + library?.artists.orEmpty() + playlists()).filter { it.matches() },
        )
    }

    private fun groupOf(kind: MusicKind) = when (kind) {
        MusicKind.Album -> R.string.library_tab_albums
        MusicKind.Artist -> R.string.library_tab_artists
        else -> R.string.library_tab_playlists
    }

    private fun folder(id: String, title: String, type: Int, playable: Boolean = false, icon: Int? = null) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(playable)
            .setArtworkUri(icon?.let(::resourceUri)).setMediaType(type).build()).build()

    /** Playable leaf at the top of a browsed list: turns shuffle on and starts that list. */
    private fun shufflePlayItem(parentId: String) = MediaItem.Builder().setMediaId(SHUFFLE_PLAY_PREFIX + parentId)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(context.getString(R.string.common_shuffle_play))
                .setArtworkUri(resourceUri(R.drawable.ic_car_shuffle))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        ).build()

    private fun collectionItem(item: Music, group: String? = null, single: Boolean = false): MediaItem {
        known[item.id] = item
        val type = when (item.kind) {
            MusicKind.Album -> MediaMetadata.MEDIA_TYPE_ALBUM
            MusicKind.Artist -> MediaMetadata.MEDIA_TYPE_ARTIST
            else -> MediaMetadata.MEDIA_TYPE_PLAYLIST
        }
        return MediaItem.Builder().setMediaId(COLLECTION_PREFIX + item.id)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).setSubtitle(item.subtitle.ifBlank { null })
                // Browsable only: like Spotify, a tap opens the track list instead of playing at once.
                .setArtist(item.subtitle.ifBlank { null }).setArtworkUri(artwork(item)).setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(type).setExtras(itemExtras(group, if (single) STYLE_GRID else null, downloaded = false)).build()).build()
    }

    private fun trackItem(parent: String, track: Music, group: String? = null, downloaded: Boolean = false) =
        MediaItem.Builder().setMediaId(encodeTrackId(parent, track.id))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.subtitle).setSubtitle(track.subtitle)
                .setAlbumTitle(track.album.ifBlank { null }).setArtworkUri(artwork(track))
                .setIsBrowsable(false).setIsPlayable(true).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setExtras(itemExtras(group, null, downloaded)).build()).build()

    private fun itemExtras(group: String?, style: Int?, downloaded: Boolean): Bundle? {
        if (group == null && style == null && !downloaded) return null
        return Bundle().apply {
            if (group != null) putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group)
            if (style != null) putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, style)
            if (downloaded) putLong(DOWNLOAD_STATUS, DOWNLOADED)
        }
    }

    private fun note(text: Int) = MediaItem.Builder().setMediaId(NOTE)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(context.getString(text)).setIsBrowsable(false).setIsPlayable(false).build()).build()

    /** Web covers go through [CarArtworkProvider]: the car draws only content:// artwork. */
    private fun artwork(item: Music): Uri? = `in`.melo.data.largestSpotifyImage(item.imageUrl)?.let { url ->
        when {
            url.startsWith("http") -> CarArtworkProvider.uriFor(context, url)
            url.startsWith("content") -> Uri.parse(url)
            else -> null
        }
    }

    /** A tab or folder icon, drawn by the car from Melo's own resources. */
    private fun resourceUri(id: Int): Uri = Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
        .authority(context.packageName).appendPath(context.resources.getResourceTypeName(id))
        .appendPath(context.resources.getResourceEntryName(id)).build()

    /** Runs [block] off the main thread; a failure is an empty answer, never a crash in the car. */
    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val result = SettableFuture.create<T>()
        scope.launch(Dispatchers.IO) {
            try { result.set(block()) }
            catch (cancelled: CancellationException) { result.cancel(false); throw cancelled }
            catch (failure: Exception) { result.setException(failure) }
        }
        return result
    }

    companion object {
        const val ROOT = "auto:root"
        const val HOME = "auto:home"
        const val LIBRARY = "auto:library"
        const val RECENTS = "auto:recents"
        const val LIKED = "auto:liked"
        const val PLAYLISTS = "auto:playlists"
        const val ALBUMS = "auto:albums"
        const val ARTISTS = "auto:artists"
        const val DOWNLOADS = "auto:downloads"
        private const val NOTE = "auto:note"
        const val COLLECTION_PREFIX = "auto:c:"
        const val SEARCH_PREFIX = "auto:s:"
        const val HOME_SHELF_PREFIX = "auto:h:"
        const val SHUFFLE_PLAY_PREFIX = "auto:shuffle:"
        /** Between the list a track was shown in and the track: never part of either id. */
        private const val SEPARATOR = '\u001F'
        private const val LIST_LIMIT = 200
        private const val HOME_RECENTS = 8
        private const val HOME_SHELVES = 8
        private const val HOME_SHELF_ITEMS = 10
        private const val SEARCH_SONGS = 20
        private const val SEARCH_COLLECTIONS = 6
        private const val LOAD_TIMEOUT_MS = 8_000L
        private const val KEY_LIKES = "youtube_likes"
        private const val KEY_HOME_FEED = "home_feed"
        private const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
        private const val DOWNLOAD_STATUS = "android.media.extra.DOWNLOAD_STATUS"
        private const val DOWNLOADED = 2L

        const val COMMAND_LIKE = "in.melo.car.LIKE"
        const val COMMAND_SHUFFLE = "in.melo.car.SHUFFLE"
        const val COMMAND_REPEAT = "in.melo.car.REPEAT"
        const val COMMAND_RADIO = "in.melo.car.RADIO"
        private val CAR_COMMANDS = listOf(COMMAND_LIKE, COMMAND_SHUFFLE, COMMAND_REPEAT, COMMAND_RADIO)

        fun encodeTrackId(parent: String, trackId: String) = "$parent$SEPARATOR$trackId"
        fun decodeTrackId(mediaId: String): Pair<String, String>? {
            val at = mediaId.indexOf(SEPARATOR)
            return if (at <= 0 || at == mediaId.lastIndex) null else mediaId.substring(0, at) to mediaId.substring(at + 1)
        }

        /** A page of [items] as the browser asked for it; a negative or empty request is the whole list. */
        fun <T> page(items: List<T>, page: Int, pageSize: Int): List<T> {
            if (page < 0 || pageSize <= 0 || pageSize == Int.MAX_VALUE) return items
            val from = page.toLong() * pageSize
            if (from >= items.size) return emptyList()
            return items.subList(from.toInt(), minOf(items.size, (from + pageSize).toInt()))
        }

        private fun String.isLocalPlaylistId() = Music(this, "", "", MusicKind.Playlist).isLocalPlaylist

        /** Grid or list for the browsable items, list for playable ones; both spellings the car hosts read. */
        private fun styleExtras(grid: Boolean) = Bundle().apply {
            val browsable = if (grid) STYLE_GRID else STYLE_LIST
            putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true)
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, browsable)
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, STYLE_LIST)
            putInt("androidx.media.MediaBrowserCompat.Extras.CONTENT_STYLE_BROWSABLE_HINT", browsable)
            putInt("androidx.media.MediaBrowserCompat.Extras.CONTENT_STYLE_PLAYABLE_HINT", STYLE_LIST)
        }
        private const val STYLE_LIST = 1
        private const val STYLE_GRID = 2
    }
}
