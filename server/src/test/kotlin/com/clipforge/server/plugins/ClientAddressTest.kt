package com.clipforge.server.plugins

import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class ClientAddressTest {
    private fun address(trustProxy: Boolean, forwardedFor: String?) = run {
        var seen = ""
        testApplication {
            routing { get("/who") { call.respondText(call.clientAddress(trustProxy)) } }
            seen = client.get("/who") { forwardedFor?.let { header("X-Forwarded-For", it) } }.bodyAsText()
        }
        seen
    }

    @Test
    fun `behind a proxy the address the proxy added is used`() {
        assertEquals("203.0.113.7", address(trustProxy = true, forwardedFor = "203.0.113.7"))
    }

    @Test
    fun `addresses the caller made up in front of the proxy's entry are ignored`() {
        assertEquals("203.0.113.7", address(trustProxy = true, forwardedFor = "1.2.3.4, 9.9.9.9, 203.0.113.7"))
    }

    @Test
    fun `without a proxy the header is ignored, so nobody can pick their own address`() {
        assertEquals("localhost", address(trustProxy = false, forwardedFor = "203.0.113.7"))
    }
}
