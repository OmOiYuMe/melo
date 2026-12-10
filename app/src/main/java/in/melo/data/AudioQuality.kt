/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo.data

import android.content.Context
import android.net.ConnectivityManager
import `in`.melo.data.preferences.AppSettings

/**
 * How good the stream may be, chosen separately for Wi-Fi and for mobile data. The lower rungs cap
 * the YouTube Music format that is picked; High takes the best one offered; Lossless adds the switch
 * to an add-on's bit-exact copy of the same recording when one is found.
 */
enum class AudioQuality(val key: String) {
    /** The smallest stream, around 50 kbit/s. */
    LOW("low"),
    /** Up to about 128 kbit/s. */
    NORMAL("normal"),
    /** The best stream YouTube Music offers. */
    HIGH("high"),
    /** High, upgraded to an add-on's lossless copy while it plays. */
    LOSSLESS("lossless");

    /** The highest bitrate a YouTube Music format may have at this rung, or null for no limit. */
    val ceiling: Long? get() = when (this) {
        LOW -> 72_000L
        NORMAL -> 136_000L
        HIGH, LOSSLESS -> null
    }

    companion object {
        const val NORMAL_BANDWIDTH = 128_000L
        const val VERY_HIGH_BANDWIDTH = 256_000L

        val WifiDefault = LOSSLESS
        val MobileDefault = HIGH

        /** Reads a stored key; the older "auto" and "very_high" keys and unknown ones take [default]. */
        fun of(key: String, default: AudioQuality): AudioQuality = entries.firstOrNull { it.key == key } ?: default

        /** The rung that applies on the connection in use now. */
        fun current(context: Context, settings: AppSettings): AudioQuality =
            if (metered(context)) of(settings.streamingQualityMobile, MobileDefault)
            else of(settings.streamingQualityWifi, WifiDefault)

        /**
         * Downloads keep the YouTube Music file. At Lossless they keep an add-on's file instead when
         * an add-on that allows downloads holds the recording, whatever Direct Source Stream is set to:
         * that switch is for streaming, and a download is asked for its quality by this setting alone.
         */
        val DownloadRungs = listOf(LOW, NORMAL, HIGH, LOSSLESS)
        val DownloadDefault = HIGH

        fun ofDownload(key: String): AudioQuality = of(key, DownloadDefault)

        /** The rung a download fetched now is kept at, from the connection in use. */
        fun currentDownload(context: Context, settings: AppSettings): AudioQuality =
            ofDownload(if (metered(context)) settings.downloadQualityMobile else settings.downloadQualityWifi)

        private fun metered(context: Context): Boolean = runCatching {
            context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered
        }.getOrNull() ?: false
    }
}
