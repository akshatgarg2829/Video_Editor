package com.clipforge.app.data

import android.content.Context
import android.net.Uri
import com.clipforge.app.data.remote.VideoFileReader
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.jvm.javaio.toByteReadChannel

/**
 * Reads a picked video through Android's ContentResolver, which understands the `content://`
 * addresses the picker returns. The stream is read on a background thread as the upload needs it.
 */
class AndroidVideoFileReader(private val context: Context) : VideoFileReader {
    override fun open(uri: String): ByteReadChannel {
        val stream = context.contentResolver.openInputStream(Uri.parse(uri))
            ?: error("Can't open $uri")
        return stream.toByteReadChannel()
    }
}
