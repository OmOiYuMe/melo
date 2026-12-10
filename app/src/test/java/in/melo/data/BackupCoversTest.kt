/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupCoversTest {
    @get:Rule val temp = TemporaryFolder()

    private fun playlist(id: String, cover: String?) = LocalPlaylist("$LOCAL_PLAYLIST_PREFIX$id", id, emptyList(), cover)

    @Test fun ownCoverIsReadAndMovedToAnotherPhone() {
        val source = temp.newFolder("source")
        val picture = byteArrayOf(1, 2, 3, 4)
        val file = File(source, "a.jpg").apply { writeBytes(picture) }
        val playlists = listOf(playlist("one", file.toURI().toString()), playlist("two", "https://i.scdn.co/image/x"))

        val carried = readOwnCovers(playlists, source)
        assertEquals(setOf("${LOCAL_PLAYLIST_PREFIX}one"), carried.keys)

        val target = temp.newFolder("target")
        val restored = relocateCovers(playlists, carried, target) { "new.jpg" }
        val moved = restored[0].cover!!
        assertTrue(moved.contains("target"))
        assertNotEquals(playlists[0].cover, moved)
        assertArrayEquals(picture, File(java.net.URI(moved)).readBytes())
        assertEquals("https://i.scdn.co/image/x", restored[1].cover)
    }

    @Test fun coverWithoutPictureIsDropped() {
        val target = temp.newFolder("target")
        val restored = relocateCovers(
            listOf(playlist("one", "file:/data/user/0/in.melo/files/playlist-covers/gone.jpg")), emptyMap(), target,
        ) { "new.jpg" }
        assertNull(restored[0].cover)
    }

    @Test fun picturesOfNoPlaylistAreDeleted() {
        val directory = temp.newFolder("covers")
        val kept = File(directory, "kept.jpg").apply { writeBytes(byteArrayOf(1)) }
        val stale = File(directory, "stale.jpg").apply { writeBytes(byteArrayOf(2)) }
        deleteUnusedCovers(listOf(playlist("one", kept.toURI().toString())), directory)
        assertTrue(kept.exists())
        assertFalse(stale.exists())
    }

    @Test fun fileOutsideTheCoverFolderIsNotRead() {
        val directory = temp.newFolder("covers")
        val elsewhere = File(temp.newFolder("other"), "x.jpg").apply { writeBytes(byteArrayOf(1)) }
        assertNull(ownCoverFile(elsewhere.toURI().toString(), directory))
    }
}
