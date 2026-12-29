package app.suprnova.core.images

import android.content.Context
import app.suprnova.core.common.Tunables
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.disk.directory
import coil3.memory.MemoryCache
import coil3.serviceLoaderEnabled

/** The one memory and disk cache of the pictures, with the loader that uses them. There is one in a process. */
internal fun pictureLoader(context: Context): ImageLoader = ImageLoader.Builder(context)
    // Without it Coil would download with a client of its own, past the checks of hosts. So each request brings its client.
    .serviceLoaderEnabled(false)
    .memoryCache { MemoryCache.Builder().maxSizeBytes(Tunables.PICTURE_MEMORY.toLong()).build() }
    .diskCache {
        DiskCache.Builder()
            .directory(context.cacheDir.resolve("pictures"))
            .maxSizePercent(Tunables.PICTURE_DISK_SHARE)
            .minimumMaxSizeBytes(Tunables.PICTURE_DISK_MIN.toLong())
            .maximumMaxSizeBytes(Tunables.PICTURE_DISK_MAX.toLong())
            .build()
    }
    .build()

/** Empties both caches, for the cleanup of a full storage. */
internal fun ImageLoader.empty() {
    memoryCache?.clear()
    diskCache?.clear()
}
