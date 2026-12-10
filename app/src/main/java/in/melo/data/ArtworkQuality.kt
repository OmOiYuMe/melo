/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import kotlin.math.roundToInt

/**
 * The long side a resizable cover is asked for at. Wider than any phone's full-width cover, so a
 * cover is never stretched on screen; images are still decoded at the size they are drawn.
 */
internal const val ARTWORK_PX = 1200

/**
 * A cover drawn no larger than this many pixels on its long side (a list row's thumbnail) is
 * fetched at a size close to it rather than at the sharpest one: the sharpest file is several
 * times the bytes for pixels that are never shown.
 */
internal const val LIST_ARTWORK_MAX_PX = 300
private const val LIST_ARTWORK_PX = 320

private val SIZE_PART = Regex("([whs])(\\d+)")
private val SAAVN_SIZED = Regex("-(?:50x50|150x150|500x500)\\.(jpg|jpeg|png|webp)$", RegexOption.IGNORE_CASE)
private val SAAVN_SMALL = Regex("-(?:150x150|50x50)\\.(jpg|jpeg|png|webp)$", RegexOption.IGNORE_CASE)

/**
 * [url] at the highest quality its service serves, whichever list it was read from: a 120 px
 * history thumbnail and a 544 px feed cover of the same album both come out as one sharp picture.
 * Addresses from services without size variants come back unchanged.
 */
fun highestArtwork(url: String): String = artworkForDisplay(url, null)

/**
 * [url] at the size a cover drawn [displayPx] pixels on its long side needs: the sharpest one for
 * anything larger than a list thumbnail or when the size is not known, a thumbnail-sized one
 * otherwise. Addresses from services without size variants come back unchanged.
 */
fun artworkForDisplay(url: String, displayPx: Int?): String {
    if (displayPx != null && displayPx <= LIST_ARTWORK_MAX_PX) return listArtwork(url, displayPx)
    val host = url.substringAfter("://", "").substringBefore('/').lowercase()
    return when {
        host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com") -> googleImageAt(url, ARTWORK_PX, resizeLarger = false)
        host == "i.scdn.co" -> largestSpotifyImage(url) ?: url
        host.endsWith("saavncdn.com") -> url.replace(SAAVN_SMALL, "-500x500.$1")
        else -> url
    }
}

/** The thumbnail-sized file of a cover drawn [displayPx] pixels on its long side. */
private fun listArtwork(url: String, displayPx: Int): String {
    val host = url.substringAfter("://", "").substringBefore('/').lowercase()
    return when {
        host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com") -> googleImageAt(url, LIST_ARTWORK_PX, resizeLarger = true)
        host == "i.scdn.co" -> listSpotifyImage(url) ?: url
        host.endsWith("saavncdn.com") -> url.replace(
            SAAVN_SIZED, if (displayPx <= 150) "-150x150.$1" else "-500x500.$1",
        )
        else -> url
    }
}

/**
 * Google's image servers take the size after the last `=`, as `w544-h544-…` or `s120-…`. The size
 * is set to [targetPx] on its long side with the shape kept, so a wide artist banner stays wide;
 * the other options (crop, quality, format) are kept as they were. A larger one is only brought
 * down when [resizeLarger] is set. `s0`, the original, is left.
 */
private fun googleImageAt(url: String, targetPx: Int, resizeLarger: Boolean): String {
    val eq = url.lastIndexOf('=')
    if (eq < 0 || eq < url.indexOf("://")) return url
    val parts = url.substring(eq + 1).split('-')
    val sizes = parts.mapNotNull { SIZE_PART.matchEntire(it)?.groupValues?.get(2)?.toIntOrNull() }
    val longSide = sizes.maxOrNull() ?: return url
    if (longSide == 0 || longSide == targetPx || (longSide > targetPx && !resizeLarger)) return url
    val scale = targetPx.toDouble() / longSide
    val bigger = parts.map { part ->
        SIZE_PART.matchEntire(part)?.let { "${it.groupValues[1]}${(it.groupValues[2].toInt() * scale).roundToInt()}" } ?: part
    }
    return url.substring(0, eq + 1) + bigger.joinToString("-")
}
