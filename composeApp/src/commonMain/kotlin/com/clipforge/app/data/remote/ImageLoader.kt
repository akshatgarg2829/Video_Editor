package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.readRawBytes
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Downloads small pictures (project thumbnails) and keeps the most recent ones in memory, so
 * scrolling back up the list doesn't download them again.
 *
 * Why not a library like Coil? Coil is what you'd normally use, and it also caches on disk and
 * decodes for you. This tiny version shows the idea in 60 lines with what the app already has
 * (Ktor); swapping in Coil later only changes this file and RemoteImage.
 *
 * Thumbnail links carry their own signature, so no login token is sent ([SkipAuth]). The server
 * keeps each link the same for an hour, which is what makes caching by link work.
 */
class ImageLoader(
    private val client: HttpClient,
    private val baseUrl: String,
    /** How many pictures to keep. A 480 px JPEG is about 20–40 KB, so 60 is roughly 2 MB. */
    private val maxEntries: Int = 60,
) {
    // A LinkedHashMap in "access order" moves an entry to the end whenever it's read, so the
    // first entry is always the least recently used: the one to drop when full (an LRU cache).
    private val cache = LinkedHashMap<String, ByteArray>(16, 0.75f, true)
    private val lock = Mutex()

    /** The picture's bytes (JPEG/PNG), or null if it couldn't be downloaded. Never throws. */
    suspend fun load(url: String): ByteArray? {
        val full = absoluteUrl(baseUrl, url)
        lock.withLock { cache[full] }?.let { return it }
        val bytes = try {
            val response = client.get(full) { attributes.put(SkipAuth, true) }
            if (response.status.isSuccess()) response.readRawBytes() else null
        } catch (e: CancellationException) {
            throw e // the row scrolled away: stop, don't report an error
        } catch (e: Exception) {
            null // no picture is fine: the gradient stays
        } ?: return null
        lock.withLock {
            cache[full] = bytes
            while (cache.size > maxEntries) cache.remove(cache.keys.first())
        }
        return bytes
    }
}
