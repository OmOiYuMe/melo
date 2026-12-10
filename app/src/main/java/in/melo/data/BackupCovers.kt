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

/** A cover picture is a phone photo cropped square; one larger than this is not one Melo saved. */
private const val MAX_COVER_BYTES = 4 * 1024 * 1024

/**
 * The picture file of a cover chosen by the user, which Melo keeps in [directory] under an address
 * of this device only; null for a web address, another folder, or a file that is gone.
 */
internal fun ownCoverFile(cover: String?, directory: File): File? {
    if (cover == null || !cover.startsWith("file:")) return null
    val file = runCatching { File(java.net.URI(cover)) }.getOrNull() ?: return null
    return file.takeIf { it.isFile && it.parentFile?.canonicalFile == directory.canonicalFile }
}

/** The cover pictures of [playlists] by playlist id, for a backup to carry. */
internal fun readOwnCovers(playlists: List<LocalPlaylist>, directory: File): Map<String, ByteArray> =
    playlists.mapNotNull { playlist ->
        val file = ownCoverFile(playlist.cover, directory)?.takeIf { it.length() in 1..MAX_COVER_BYTES }
        file?.let { runCatching { playlist.id to it.readBytes() }.getOrNull() }
    }.toMap()

/**
 * [playlists] of a backup made on another phone, with each cover made to point at a file of this
 * one. A picture the backup carries is written under a new name in [directory] (a new address, so
 * no cached thumbnail shows an older picture); a cover of this device's own kind without a picture
 * is dropped, as its address leads nowhere, and the playlist shows its tracks' covers again.
 */
internal fun relocateCovers(
    playlists: List<LocalPlaylist>,
    pictures: Map<String, ByteArray>,
    directory: File,
    newName: () -> String,
): List<LocalPlaylist> = playlists.map { playlist ->
    val picture = pictures[playlist.id]?.takeIf { it.size in 1..MAX_COVER_BYTES }
    when {
        picture != null -> {
            val written = runCatching {
                directory.mkdirs()
                File(directory, newName()).apply { writeBytes(picture) }
            }.getOrNull()
            playlist.copy(cover = written?.toURI()?.toString())
        }
        playlist.cover?.startsWith("file:") == true && ownCoverFile(playlist.cover, directory) == null -> playlist.copy(cover = null)
        else -> playlist
    }
}

/** Deletes the pictures in [directory] that none of [playlists] uses any longer. */
internal fun deleteUnusedCovers(playlists: List<LocalPlaylist>, directory: File) {
    val used = playlists.mapNotNull { ownCoverFile(it.cover, directory)?.canonicalFile }.toSet()
    directory.listFiles()?.forEach { file -> if (file.isFile && file.canonicalFile !in used) file.delete() }
}
