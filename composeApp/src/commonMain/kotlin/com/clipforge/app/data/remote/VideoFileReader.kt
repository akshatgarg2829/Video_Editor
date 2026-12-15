package com.clipforge.app.data.remote

import io.ktor.utils.io.ByteReadChannel

/**
 * Opens a picked video for reading, so it can be streamed to the server bit by bit
 * (a 2 GB video never has to fit in memory).
 *
 * Each platform provides its own: Android reads `content://` URIs through the ContentResolver.
 */
fun interface VideoFileReader {
    /** Opens [uri] (from [com.clipforge.app.domain.model.PickedVideo.uri]). Throws if it can't be read. */
    fun open(uri: String): ByteReadChannel
}
