package com.clipforge.server.account

import com.auth0.jwt.JWT
import com.auth0.jwt.algorithms.Algorithm
import com.clipforge.server.db.PurchasesTable
import com.clipforge.server.db.query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory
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
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.Base64
import java.util.Date

/** Body of `POST /api/v1/billing/google`: a subscription the app just bought with Google Play. */
@Serializable data class VerifyPurchaseRequest(val productId: String, val purchaseToken: String)

/** Reply to `GET /api/v1/billing/config`. */
@Serializable data class BillingConfigDto(val enabled: Boolean, val productIds: List<String>)

/**
 * Asks Google Play whether a subscription purchase is real and active. Returns when it runs out,
 * or null when it isn't valid.
 */
fun interface PurchaseVerifier {
    suspend fun expiry(productId: String, purchaseToken: String): Instant?
}

/**
 * The real check, with the Google Play Developer API: a service account (its JSON key file in
 * GOOGLE_PLAY_SERVICE_ACCOUNT) signs in, then reads the subscription for GOOGLE_PLAY_PACKAGE.
 */
class GooglePlayVerifier(private val packageName: String, serviceAccountFile: Path) : PurchaseVerifier {
    private val log = LoggerFactory.getLogger(GooglePlayVerifier::class.java)
    private val http = HttpClient.newHttpClient()
    private val json = Json { ignoreUnknownKeys = true }
    private val account = json.parseToJsonElement(Files.readString(serviceAccountFile)).jsonObject
    private val clientEmail = account["client_email"]!!.jsonPrimitive.content
    private val tokenUri = account["token_uri"]?.jsonPrimitive?.content ?: "https://oauth2.googleapis.com/token"
    private val privateKey: RSAPrivateKey = account["private_key"]!!.jsonPrimitive.content.let { pem ->
        val der = Base64.getMimeDecoder().decode(pem.replace(Regex("-----[A-Z ]+-----"), ""))
        KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(der)) as RSAPrivateKey
    }

    override suspend fun expiry(productId: String, purchaseToken: String): Instant? = withContext(Dispatchers.IO) {
        try {
            val url = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications/" +
                "${enc(packageName)}/purchases/subscriptionsv2/tokens/${enc(purchaseToken)}"
            val response = http.send(
                HttpRequest.newBuilder(URI(url)).header("Authorization", "Bearer ${accessToken()}").GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            if (response.statusCode() != 200) {
                log.info("Google Play refused purchase check ({}): {}", response.statusCode(), response.body().take(300))
                return@withContext null
            }
            parseExpiry(json.parseToJsonElement(response.body()).jsonObject, productId)
        } catch (e: Exception) {
            log.warn("Couldn't check a purchase with Google Play: {}", e.message)
            null
        }
    }

    private fun accessToken(): String {
        val now = Instant.now()
        val assertion = JWT.create()
            .withIssuer(clientEmail)
            .withAudience(tokenUri)
            .withClaim("scope", "https://www.googleapis.com/auth/androidpublisher")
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
        return json.parseToJsonElement(response.body()).jsonObject["access_token"]!!.jsonPrimitive.content
    }

    private fun enc(s: String) = URLEncoder.encode(s, Charsets.UTF_8)

    companion object {
        /** Active (or in its grace period) → the latest expiry of the line item for [productId]. Public for tests. */
        fun parseExpiry(body: JsonObject, productId: String): Instant? {
            val state = body["subscriptionState"]?.jsonPrimitive?.content
            if (state != "SUBSCRIPTION_STATE_ACTIVE" && state != "SUBSCRIPTION_STATE_IN_GRACE_PERIOD") return null
            return body["lineItems"]?.jsonArray
                ?.map { it.jsonObject }
                ?.filter { it["productId"]?.jsonPrimitive?.content == productId }
                ?.mapNotNull { it["expiryTime"]?.jsonPrimitive?.content?.let(Instant::parse) }
                ?.maxOrNull()
        }
    }
}

/**
 * For trying the Pro flow without a Play Console: BILLING_TEST_MODE=true accepts purchase tokens
 * starting with "test-" for 30 days. Never turn it on for real users.
 */
class TestPurchaseVerifier(private val clock: Clock) : PurchaseVerifier {
    override suspend fun expiry(productId: String, purchaseToken: String): Instant? =
        if (purchaseToken.startsWith("test-")) clock.instant().plusSeconds(30L * 24 * 3600) else null
}

sealed interface BillingResult {
    data class Success(val profile: ProfileDto) : BillingResult
    data object NotConfigured : BillingResult
    data object Invalid : BillingResult
}

/** Turns a Google Play subscription into the Pro plan, after checking it with Google. */
class BillingService(
    private val verifier: PurchaseVerifier?,
    private val productIds: List<String>,
    private val profiles: ProfileRepository,
    private val me: MeService,
    private val db: Database,
    private val clock: Clock,
) {
    fun config() = BillingConfigDto(enabled = verifier != null, productIds = productIds)

    suspend fun verify(userId: String, request: VerifyPurchaseRequest): BillingResult {
        val check = verifier ?: return BillingResult.NotConfigured
        if (request.productId !in productIds || request.purchaseToken.isBlank() || request.purchaseToken.length > 500) return BillingResult.Invalid
        val expires = check.expiry(request.productId, request.purchaseToken) ?: return BillingResult.Invalid
        if (!expires.isAfter(clock.instant())) return BillingResult.Invalid
        val owner = db.query {
            PurchasesTable.selectAll().where { PurchasesTable.purchaseToken eq request.purchaseToken }.map { it[PurchasesTable.userId] }.singleOrNull()
        }
        // One purchase can't make two accounts Pro.
        if (owner != null && owner != userId) return BillingResult.Invalid
        db.query {
            if (owner == null) {
                PurchasesTable.insert {
                    it[purchaseToken] = request.purchaseToken
                    it[PurchasesTable.userId] = userId
                    it[productId] = request.productId
                    it[expiresAt] = expires.atOffset(ZoneOffset.UTC)
                    it[createdAt] = clock.instant().atOffset(ZoneOffset.UTC)
                }
            } else {
                PurchasesTable.update({ PurchasesTable.purchaseToken eq request.purchaseToken }) { it[expiresAt] = expires.atOffset(ZoneOffset.UTC) }
            }
        }
        profiles.setPlan(userId, Plan.Pro, expires)
        return BillingResult.Success(me.profile(userId)!!)
    }
}
