package com.clipforge.server.plugins

import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.install
import io.ktor.server.request.receiveText
import io.ktor.server.response.respondText
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlin.test.Test
import kotlin.test.assertEquals

class BodyLimitTest {
    @Test
    fun `small bodies pass, oversized ones are refused before the route reads them`() = testApplication {
        install(io.ktor.server.plugins.contentnegotiation.ContentNegotiation) { json() }
        install(BodyLimit)
        routing { post("/api/v1/x") { call.respondText(call.receiveText().length.toString()) } }
        assertEquals(HttpStatusCode.OK, client.post("/api/v1/x") { setBody("hello") }.status)
        val big = client.post("/api/v1/x") { setBody(ByteArray((MAX_BODY_BYTES + 1).toInt())) }
        assertEquals(HttpStatusCode.PayloadTooLarge, big.status)
    }
}
