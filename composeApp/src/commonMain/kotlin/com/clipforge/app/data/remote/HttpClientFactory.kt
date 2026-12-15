package com.clipforge.app.data.remote

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.bearerAuth
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.defaultRequest
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.util.AttributeKey
import kotlinx.serialization.json.Json

/**
 * Put on a request that must NOT carry our login token, e.g. uploading a file to a signed
 * storage link: the link is the permission, and the token must never be sent to S3.
 */
val SkipAuth = AttributeKey<Boolean>("SkipAuth")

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

    /**
     * @param accessToken returns the saved token, if any. It's added to every request as
     *   `Authorization: Bearer <token>`, which is how the server knows who is calling.
     */
    fun create(
        baseUrl: String,
        engine: HttpClientEngine? = null,
        accessToken: () -> String? = { null },
    ): HttpClient {
        println("ClipforgeApi: using server $baseUrl") // visible in Logcat
        val config: HttpClientConfig<*>.() -> Unit = {
            // Error statuses are handled by us (see AuthApi), not thrown by Ktor.
            expectSuccess = false

            install(ContentNegotiation) { json(json) }

            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                requestTimeoutMillis = 20_000
            }

            // Adds the saved token to every request.
            install(
                createClientPlugin("BearerToken") {
                    onRequest { request, _ ->
                        if (request.attributes.getOrNull(SkipAuth) != true) {
                            accessToken()?.let { request.bearerAuth(it) }
                        }
                    }
                },
            )

            // Every request starts from the base URL and sends JSON.
            defaultRequest {
                url(baseUrl.trimEnd('/') + "/")
                contentType(ContentType.Application.Json)
            }
        }
        return if (engine != null) HttpClient(engine, config) else HttpClient(config)
    }
}
