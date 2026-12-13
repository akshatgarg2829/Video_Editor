package com.clipforge.server.plugins

import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import kotlinx.serialization.json.Json

/** Lets routes read and write Kotlin objects as JSON. */
fun Application.configureSerialization() {
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true // an older server still accepts newer app requests
                encodeDefaults = true    // always send fields like tokenType
                explicitNulls = false
            },
        )
    }
}
