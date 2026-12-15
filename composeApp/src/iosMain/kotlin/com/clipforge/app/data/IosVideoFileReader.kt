package com.clipforge.app.data

import com.clipforge.app.data.remote.VideoFileReader
import io.ktor.utils.io.ByteReadChannel

/** iOS can't pick videos yet (see VideoPicker.ios.kt), so there is nothing to read. */
class IosVideoFileReader : VideoFileReader {
    override fun open(uri: String): ByteReadChannel = error("Reading videos isn't available on iOS yet")
}
