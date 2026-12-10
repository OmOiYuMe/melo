/*
 * Copyright (C) 2026 Melo Project
 *
 * Licensed under the GNU General Public License, version 3 or later.
 * You may obtain a copy of the License at
 *
 *      https://www.gnu.org/licenses/gpl-3.0.html
 */
package `in`.melo

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import `in`.melo.data.NetworkMonitor
import `in`.melo.data.UsageAnalytics
import `in`.melo.data.preferences.SettingsStore
import java.io.File

class MeloApplication : Application(), ImageLoaderFactory {
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    override fun onCreate() {
        super.onCreate()
        // Sheets and swipe rows recompute their anchors when their size changes, and wait for
        // them rather than throwing when one is placed before its first measure.
        androidx.compose.material3.ComposeMaterial3Flags.isAnchoredDraggableComponentsInvalidationFixEnabled = true
        androidx.compose.material3.ComposeMaterial3Flags.isAnchoredDraggableComponentsStrictOffsetCheckEnabled = false
        val analyticsEnabled = SettingsStore.get(this).settings.value.analyticsEnabled
        `in`.melo.data.CrashReporting.setEnabled(SettingsStore.get(this).settings.value.crashReportsEnabled)
        `in`.melo.data.MeloTelemetry.initialize(this)
        `in`.melo.together.Together.init(this)
        UsageAnalytics.setEnabled(this, analyticsEnabled)
        `in`.melo.data.diagnostics.DiagnosticLog.init(this)
        `in`.melo.data.diagnostics.DiagnosticLog.catchCrashes()
        `in`.melo.data.diagnostics.DiagnosticLog.recordPastExits(this)
        NetworkMonitor.start(this)
        `in`.melo.utils.Formats.init(this)
        `in`.melo.data.settings.MixSettings.bind(this)
        `in`.melo.playback.smart.AutomixModels.install(this)
        `in`.melo.data.scrobbling.ScrobbleRetry.install(this)
        `in`.melo.data.lyrics.LyricsTranslation.cacheDir = cacheDir
        `in`.melo.data.youtube.YouTubeMusic.init(this)
        `in`.melo.data.youtube.TrackMatcher.init(this)
        `in`.melo.data.youtube.YouTubeAccount.init(this)
        `in`.melo.data.youtube.innertubex.InnerTubeXResolver.init(this)
    }

    /** Covers stay on disk whatever the CDN's cache headers say: they never change for a given address. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .diskCache {
            DiskCache.Builder().directory(File(noBackupFilesDir, "image-cache")).maxSizeBytes(IMAGE_CACHE_BYTES).build()
        }
        .respectCacheHeaders(false)
        // A cover at its sharpest, whatever size the list it came from asked for; only a thumbnail
        // is fetched at a small size, so a page of search results is not a page of full-size files.
        .components {
            add(`in`.melo.data.LocalTrackArtFetcher.Factory())
            add(coil.map.Mapper<String, String> { data, options -> `in`.melo.data.artworkForDisplay(data, displayedPx(options)) })
            add(coil.map.Mapper<android.net.Uri, android.net.Uri> { data, options ->
                if (data.scheme == "http" || data.scheme == "https") {
                    android.net.Uri.parse(`in`.melo.data.artworkForDisplay(data.toString(), displayedPx(options)))
                } else data
            })
        }
        // Without network a cover comes from disk or not at all, at once rather than after a timeout.
        .okHttpClient {
            okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                if (!NetworkMonitor.online.value) throw java.io.IOException("No connection")
                chain.proceed(chain.request())
            }.build()
        }
        .build()

    /** The long side the cover is drawn at, or null when either side is not known yet. */
    private fun displayedPx(options: coil.request.Options): Int? {
        val width = (options.size.width as? coil.size.Dimension.Pixels)?.px ?: return null
        val height = (options.size.height as? coil.size.Dimension.Pixels)?.px ?: return null
        return maxOf(width, height)
    }

    private companion object { const val IMAGE_CACHE_BYTES = 1024L * 1024 * 1024 }
}
