/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtworkQualityTest {
    @Test fun youtubeCoverIsAskedForLarge() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj",
            highestArtwork("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"),
        )
        assertEquals("https://yt3.ggpht.com/abc=s1200-c-k-no-rj", highestArtwork("https://yt3.ggpht.com/abc=s88-c-k-no-rj"))
    }

    @Test fun wideBannerKeepsItsShape() {
        assertEquals(
            "https://lh3.googleusercontent.com/b=w1200-h500-p-l90-rj",
            highestArtwork("https://lh3.googleusercontent.com/b=w720-h300-p-l90-rj"),
        )
    }

    @Test fun largeOrOriginalIsLeftAlone() {
        val big = "https://lh3.googleusercontent.com/b=w1440-h600-p-l90-rj"
        assertEquals(big, highestArtwork(big))
        val original = "https://lh3.googleusercontent.com/b=s0"
        assertEquals(original, highestArtwork(original))
    }

    @Test fun spotifyAndSaavnTakeTheirLargest() {
        assertEquals(
            "https://i.scdn.co/image/ab67616d0000b273" + "0".repeat(24),
            highestArtwork("https://i.scdn.co/image/ab67616d00004851" + "0".repeat(24)),
        )
        assertEquals(
            "https://c.saavncdn.com/123/Song-2020-500x500.jpg",
            highestArtwork("https://c.saavncdn.com/123/Song-2020-150x150.jpg"),
        )
    }

    @Test fun otherHostsAreUntouched() {
        val still = "https://i.ytimg.com/vi/xyz/hqdefault.jpg"
        assertEquals(still, highestArtwork(still))
    }

    @Test fun thumbnailsAreFetchedSmall() {
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w320-h320-l90-rj",
            artworkForDisplay("https://lh3.googleusercontent.com/abc=w120-h120-l90-rj", 130),
        )
        assertEquals(
            "https://lh3.googleusercontent.com/abc=w320-h320-l90-rj",
            artworkForDisplay("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj", 130),
        )
        assertEquals(
            "https://i.scdn.co/image/ab67616d00001e02" + "0".repeat(24),
            artworkForDisplay("https://i.scdn.co/image/ab67616d0000b273" + "0".repeat(24), 130),
        )
        assertEquals(
            "https://i.scdn.co/image/ab6761610000f178" + "0".repeat(24),
            artworkForDisplay("https://i.scdn.co/image/ab6761610000e5eb" + "0".repeat(24), 300),
        )
        assertEquals(
            "https://c.saavncdn.com/123/Song-2020-150x150.jpg",
            artworkForDisplay("https://c.saavncdn.com/123/Song-2020-500x500.jpg", 130),
        )
    }

    @Test fun largerOrUnknownSizesStaySharp() {
        val small = "https://lh3.googleusercontent.com/abc=w120-h120-l90-rj"
        assertEquals("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj", artworkForDisplay(small, 301))
        assertEquals("https://lh3.googleusercontent.com/abc=w1200-h1200-l90-rj", artworkForDisplay(small, null))
    }
}
