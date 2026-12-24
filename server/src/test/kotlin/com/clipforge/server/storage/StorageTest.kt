package com.clipforge.server.storage

import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LocalFileStorageTest {

    private val now = Instant.parse("2026-01-01T10:00:00Z")
    private val dir = Files.createTempDirectory("storage-test")
    private fun storage(at: Instant = now) = LocalFileStorage(dir, "secret", Clock.fixed(at, ZoneOffset.UTC))

    private fun query(url: String) = url.substringAfter('?').split('&').associate {
        it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
    }

    private fun LocalFileStorage.check(url: String, key: String = "media/u1/m1"): LocalFileStorage.LinkProblem? {
        val q = query(url)
        return verify(key, q["expires"]?.toLong(), q["size"]?.toLong(), q["type"], q["signature"])
    }

    @Test
    fun `deleting a user's folder removes only that user's files`() = runBlocking {
        val s = storage()
        val src = Files.createTempFile("src", ".bin").also { Files.writeString(it, "x") }
        s.upload("thumbs/u1/a", src, "image/jpeg")
        s.upload("thumbs/u1/b", src, "image/jpeg")
        s.upload("thumbs/u10/a", src, "image/jpeg")
        s.deleteFolder("thumbs/u1")
        assertNull(s.sizeOf("thumbs/u1/a"))
        assertNull(s.sizeOf("thumbs/u1/b"))
        assertEquals(1L, s.sizeOf("thumbs/u10/a"))
        assertFailsWith<IllegalArgumentException> { s.deleteFolder("../outside") }
        Unit
    }

    @Test
    fun `a fresh link verifies`() {
        val url = storage().presignUpload("media/u1/m1", "video/mp4", 10, now.plusSeconds(60)).url
        assertTrue(url.startsWith("/api/v1/storage/media/u1/m1?"))
        assertNull(storage().check(url))
    }

    @Test
    fun `an expired link is reported as expired`() {
        val url = storage().presignUpload("media/u1/m1", "video/mp4", 10, now.plusSeconds(60)).url
        assertEquals(LocalFileStorage.LinkProblem.Expired, storage(now.plusSeconds(61)).check(url))
    }

    @Test
    fun `a link for another key or another secret doesn't verify`() {
        val url = storage().presignUpload("media/u1/m1", "video/mp4", 10, now.plusSeconds(60)).url
        assertEquals(LocalFileStorage.LinkProblem.Invalid, storage().check(url, key = "media/u1/m2"))
        val other = LocalFileStorage(dir, "another-secret", Clock.fixed(now, ZoneOffset.UTC))
        assertEquals(LocalFileStorage.LinkProblem.Invalid, other.check(url))
    }

    @Test
    fun `writes keep the bytes and enforce the limit`() = runBlocking {
        val s = storage()
        assertEquals(5L, s.write("media/u1/a", ByteReadChannel(ByteArray(5) { 7 }), maxBytes = 5))
        assertEquals(5L, s.sizeOf("media/u1/a"))
        assertNull(s.write("media/u1/b", ByteReadChannel(ByteArray(6)), maxBytes = 5))
        assertNull(s.sizeOf("media/u1/b"))
        s.delete("media/u1/a")
        assertNull(s.sizeOf("media/u1/a"))
    }

    @Test
    fun `keys that could escape the folder are rejected`() {
        assertTrue(!LocalFileStorage.isValidKey("../etc/passwd"))
        assertTrue(!LocalFileStorage.isValidKey("media//x"))
        assertTrue(!LocalFileStorage.isValidKey("/abs"))
        assertFailsWith<IllegalArgumentException> { runBlocking { storage().sizeOf("../x") } }
    }
}

class S3FileStorageTest {
    private val now = Instant.now()

    @Test
    fun `presigned S3 links are signed and path-style`() {
        val storage = S3FileStorage(
            S3Settings(endpoint = "http://localhost:9000", region = "us-east-1", bucket = "clips", accessKey = "test", secretKey = "test-secret"),
            Clock.fixed(now, ZoneOffset.UTC),
        )
        val upload = storage.presignUpload("media/u1/m1", "video/mp4", 10, now.plusSeconds(600))
        assertEquals("PUT", upload.method)
        assertTrue(upload.url.startsWith("http://localhost:9000/clips/media/u1/m1?"), upload.url)
        assertTrue("X-Amz-Signature=" in upload.url)
        assertEquals("video/mp4", upload.headers["Content-Type"])
    }
}
