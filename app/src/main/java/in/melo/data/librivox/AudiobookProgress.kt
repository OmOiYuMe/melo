/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data.librivox

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/** Where the listener is in a book: the chapter file and the position in it. */
data class AudiobookBookmark(
    val book: AudiobookSummary,
    val fileName: String,
    val positionMs: Long,
    val updatedAt: Long,
)

/**
 * The place reached in each book, kept on the phone. A book is remembered once it is played from
 * its page; the player then moves the bookmark as the chapters play, so the book resumes where it
 * was left even after another queue played in between.
 */
object AudiobookProgress {
    private const val PREFS = "melo_audiobooks"
    private const val KEY = "bookmarks"
    private const val MAX_BOOKS = 30

    private val mutableBookmarks = MutableStateFlow<List<AudiobookBookmark>>(emptyList())
    private var loaded = false

    /** Most recently listened first. */
    fun bookmarks(context: Context): StateFlow<List<AudiobookBookmark>> {
        load(context)
        return mutableBookmarks.asStateFlow()
    }

    fun of(context: Context, bookId: String): AudiobookBookmark? {
        load(context)
        return mutableBookmarks.value.firstOrNull { it.book.id == bookId }
    }

    /** Remembers [book] as being listened to, starting at [fileName]. */
    fun start(context: Context, book: AudiobookSummary, fileName: String, positionMs: Long = 0) {
        load(context)
        save(context, AudiobookBookmark(book, fileName, positionMs, System.currentTimeMillis()))
    }

    /** Moves the bookmark of a remembered book; anything else the player reports is ignored. */
    fun record(context: Context, queueId: String, positionMs: Long) {
        val (bookId, file) = LibriVox.chapterOf(queueId) ?: return
        load(context)
        val known = mutableBookmarks.value.firstOrNull { it.book.id == bookId } ?: return
        if (known.fileName == file && kotlin.math.abs(known.positionMs - positionMs) < 1_000) return
        save(context, known.copy(fileName = file, positionMs = positionMs.coerceAtLeast(0), updatedAt = System.currentTimeMillis()))
    }

    fun forget(context: Context, bookId: String) {
        load(context)
        mutableBookmarks.value = mutableBookmarks.value.filterNot { it.book.id == bookId }
        write(context)
    }

    private fun save(context: Context, bookmark: AudiobookBookmark) {
        mutableBookmarks.value = (listOf(bookmark) + mutableBookmarks.value.filterNot { it.book.id == bookmark.book.id })
            .take(MAX_BOOKS)
        write(context)
    }

    @Synchronized
    private fun load(context: Context) {
        if (loaded) return
        loaded = true
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return
        mutableBookmarks.value = runCatching { decode(raw) }.getOrDefault(emptyList())
    }

    private fun write(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY, encode(mutableBookmarks.value)).apply()
    }

    /** The places kept in each book, as a backup holds them. */
    fun exportJson(context: Context): String = encode(bookmarks(context).value)

    /** Makes the books of a backup's [exportJson] the places kept. */
    fun restore(context: Context, bookmarks: List<AudiobookBookmark>) {
        load(context)
        mutableBookmarks.value = bookmarks.take(MAX_BOOKS)
        write(context)
    }

    internal fun encode(bookmarks: List<AudiobookBookmark>): String = org.json.JSONArray().apply {
        bookmarks.forEach { mark ->
            put(JSONObject()
                .put("id", mark.book.id).put("title", mark.book.title).put("author", mark.book.author)
                .put("runtime", mark.book.runtime).put("file", mark.fileName)
                .put("position", mark.positionMs).put("at", mark.updatedAt))
        }
    }.toString()

    internal fun decode(raw: String): List<AudiobookBookmark> {
        val array = org.json.JSONArray(raw)
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifBlank { return@mapNotNull null }
            val file = o.optString("file").ifBlank { return@mapNotNull null }
            AudiobookBookmark(
                AudiobookSummary(id, o.optString("title"), o.optString("author"), o.optString("runtime")),
                file, o.optLong("position"), o.optLong("at"),
            )
        }
    }
}
