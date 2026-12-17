package com.clipforge.app.data.remote

import io.ktor.utils.io.ByteReadChannel

/**
 * Saves a downloaded video where the phone's gallery shows it (Android: Movies/Clipforge through
 * MediaStore, no storage permission needed). Each platform provides its own.
 */
fun interface GallerySaver {
    /**
     * Writes [source] (a download) as [fileName] and returns the saved video's address
     * (Android: a content:// URI) for sharing. [onProgress] gets the bytes written so far.
     * Throws if saving isn't possible.
     */
    suspend fun saveVideo(fileName: String, sizeBytes: Long, source: ByteReadChannel, onProgress: (Long) -> Unit): String

    /** Saves a picture (a cover) as [fileName] in the gallery and returns its address. */
    suspend fun saveImage(fileName: String, bytes: ByteArray): String = throw UnsupportedOperationException("Saving pictures isn't available on this phone yet.")

    /** How much space the app's temporary files take, in bytes. */
    fun cacheBytes(): Long = 0

    /** Deletes the app's temporary files (downloaded pictures, leftovers). */
    fun clearCache() {}
}
