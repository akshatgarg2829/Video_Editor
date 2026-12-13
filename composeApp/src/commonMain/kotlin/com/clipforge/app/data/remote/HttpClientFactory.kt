package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * Builds the one [HttpClient] the app uses for every API call.
 *
 * Without an [engine] Ktor picks the platform's own: OkHttp on Android, NSURLSession on iOS
 * (whichever is on the classpath). Tests pass a `MockEngine` instead.
 */
object HttpClientFactory {

    /** Lenient JSON: new fields the server adds later won't break older app versions. */
    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
    }

    fun create(baseUrl: String, engine: HttpClientEngine? = null): HttpClient {
        println("ClipforgeApi: using server $baseUrl") // visible in Logcat
        val config: HttpClientConfig<*>.() -> Unit = {
            // Error statuses are handled by us (see AuthApi), not thrown by Ktor.
            expectSuccess = false

            install(ContentNegotiation) { json(json) }

            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 20_000
            }

            // Every request starts from the base URL and sends JSON.
            defaultRequest {
                url(baseUrl.trimEnd('/') + "/")
                contentType(ContentType.Application.Json)
            }
        }
        return if (engine != null) HttpClient(engine, config) else HttpClient(config)
    }
}
