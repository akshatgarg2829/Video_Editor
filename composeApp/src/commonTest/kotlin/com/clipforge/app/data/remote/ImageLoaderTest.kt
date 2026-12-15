package com.clipforge.app.data.remote

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ImageLoaderTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun loader(maxEntries: Int = 60): ImageLoader {
        val client = HttpClientFactory.create(
            baseUrl = "http://test.local:8080",
            engine = MockEngine { request ->
                requests += request
                if ("missing" in request.url.encodedPath) respond("", HttpStatusCode.Forbidden)
                else respond(request.url.encodedPath.encodeToByteArray(), HttpStatusCode.OK)
            },
            accessToken = { "secret-token" },
        )
        return ImageLoader(client, "http://test.local:8080", maxEntries)
    }

    @Test
    fun downloadsOnceThenServesFromMemory() = runTest {
        val images = loader()
        val first = images.load("/api/v1/storage/thumbs/a?signature=s")
        val again = images.load("/api/v1/storage/thumbs/a?signature=s")
        assertContentEquals("/api/v1/storage/thumbs/a".encodeToByteArray(), first)
        assertContentEquals(first, again)
        assertEquals(1, requests.size)
        assertEquals("http://test.local:8080/api/v1/storage/thumbs/a?signature=s", requests.single().url.toString())
        assertNull(requests.single().headers[HttpHeaders.Authorization]) // the link is the permission
    }

    @Test
    fun aFailedDownloadIsNullAndNotCached() = runTest {
        val images = loader()
        assertNull(images.load("/missing"))
        assertNull(images.load("/missing"))
        assertEquals(2, requests.size)
    }

    @Test
    fun forgetsTheLeastRecentlyUsedWhenFull() = runTest {
        val images = loader(maxEntries = 2)
        images.load("/a"); images.load("/b")
        images.load("/a")          // "a" is now the most recently used
        images.load("/c")          // full: "b" is dropped
        requests.clear()
        images.load("/a"); images.load("/c")
        assertEquals(0, requests.size)
        images.load("/b")
        assertEquals(1, requests.size)
    }
}
