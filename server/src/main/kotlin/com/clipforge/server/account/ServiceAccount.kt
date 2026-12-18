package com.clipforge.server.account

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyFactory
import java.security.interfaces.RSAPrivateKey
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64
import java.util.Date

/**
 * A Google Cloud service account (the JSON key file downloaded from the Firebase or Google Cloud
 * console). It proves who the server is to Google: a short JWT signed with the account's private
 * key is swapped for an access token, kept until a minute before it runs out.
 */
class ServiceAccount(file: Path, private val scope: String) {
    private val http = HttpClient.newHttpClient()
    private val json = Json { ignoreUnknownKeys = true }
    private val account = json.parseToJsonElement(Files.readString(file)).jsonObject
    private val clientEmail = account["client_email"]!!.jsonPrimitive.content
    private val tokenUri = account["token_uri"]?.jsonPrimitive?.content ?: "https://oauth2.googleapis.com/token"
    private val privateKey: RSAPrivateKey = account["private_key"]!!.jsonPrimitive.content.let { pem ->
        val der = Base64.getMimeDecoder().decode(pem.replace(Regex("-----[A-Z ]+-----"), ""))
        KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)) as RSAPrivateKey
    }

    /** The Google Cloud / Firebase project the key belongs to. */
    val projectId: String? = account["project_id"]?.jsonPrimitive?.content

    private var token: String? = null
    private var expires: Instant = Instant.EPOCH

    /** Blocking (call it on Dispatchers.IO). */
    @Synchronized
    fun accessToken(): String {
        val now = Instant.now()
        token?.let { if (now.isBefore(expires.minusSeconds(60))) return it }
        val assertion = JWT.create()
            .withIssuer(clientEmail)
            .withAudience(tokenUri)
            .withClaim("scope", scope)
            .withIssuedAt(Date.from(now))
            .withExpiresAt(Date.from(now.plusSeconds(600)))
            .sign(Algorithm.RSA256(null, privateKey))
        val body = "grant_type=${enc("urn:ietf:params:oauth:grant-type:jwt-bearer")}&assertion=$assertion"
        val response = http.send(
            HttpRequest.newBuilder(URI(tokenUri)).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        check(response.statusCode() == 200) { "service account sign-in failed (${response.statusCode()})" }
        val answer = json.parseToJsonElement(response.body()).jsonObject
        val fresh = answer["access_token"]!!.jsonPrimitive.content
        token = fresh
        expires = now.plusSeconds(answer["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600)
        return fresh
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
}
