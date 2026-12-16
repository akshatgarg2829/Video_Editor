package com.clipforge.server.plugins

import io.ktor.util.cio.ChannelWriteException
import io.ktor.utils.io.ClosedByteChannelException
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StatusPagesTest {
    @Test
    fun `a client hanging up mid-answer is recognised`() {
        // What Ktor's Netty engine throws when a video player stops reading (seen in the server log).
        assertTrue(ClosedByteChannelException(ChannelWriteException("Cannot write to channel", IOException("Broken pipe"))).isClientGone())
        assertTrue(RuntimeException("wrapper", ChannelWriteException("Cannot write to channel", IOException("x"))).isClientGone())
        // Windows' wording for the same thing.
        assertTrue(IOException("An established connection was aborted by the software in your host machine").isClientGone())
        assertTrue(IOException("Connection reset by peer").isClientGone())
    }

    @Test
    fun `real errors are still errors`() {
        assertFalse(IllegalStateException("boom").isClientGone())
        assertFalse(IOException("No space left on device").isClientGone())
    }
}
