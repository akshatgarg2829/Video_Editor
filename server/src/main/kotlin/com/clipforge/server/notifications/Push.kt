package com.clipforge.server.notifications

import com.clipforge.server.account.ServiceAccount
import com.clipforge.server.db.DeviceTokensTable
import com.clipforge.server.db.query
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneOffset

// =====================================================================================
// Which phones a user has
// =====================================================================================

/** `POST /api/v1/me/devices`: this phone's push token (from Firebase on the phone). */
@Serializable
data class RegisterDeviceRequest(val token: String, val platform: String = "android")

interface DeviceTokenRepository {
    /** Saves the token for [userId]; a token another account had (same phone, new login) moves over. */
    suspend fun register(userId: String, token: String, platform: String, now: Instant)
    suspend fun remove(userId: String, token: String)
    /** A token Firebase says is gone (app uninstalled, data cleared). */
    suspend fun forget(token: String)
    suspend fun tokens(userId: String): List<String>
}

class DatabaseDeviceTokenRepository(private val db: Database) : DeviceTokenRepository {
    override suspend fun register(userId: String, token: String, platform: String, now: Instant) {
        db.query {
            val time = now.atOffset(ZoneOffset.UTC)
            val updated = DeviceTokensTable.update({ DeviceTokensTable.token eq token }) {
                it[DeviceTokensTable.userId] = userId
                it[DeviceTokensTable.platform] = platform
                it[updatedAt] = time
            }
            if (updated == 0) {
                DeviceTokensTable.insert {
                    it[DeviceTokensTable.token] = token
                    it[DeviceTokensTable.userId] = userId
                    it[DeviceTokensTable.platform] = platform
                    it[createdAt] = time
                    it[updatedAt] = time
                }
            }
        }
    }

    override suspend fun remove(userId: String, token: String) {
        db.query { DeviceTokensTable.deleteWhere { (DeviceTokensTable.token eq token) and (DeviceTokensTable.userId eq userId) } }
    }

    override suspend fun forget(token: String) {
        db.query { DeviceTokensTable.deleteWhere { DeviceTokensTable.token eq token } }
    }

    override suspend fun tokens(userId: String): List<String> = db.query {
        DeviceTokensTable.selectAll().where { DeviceTokensTable.userId eq userId }.map { it[DeviceTokensTable.token] }
    }
}

// =====================================================================================
// Sending
// =====================================================================================

/** One push: what the phone shows, plus [data] the app reads when it's tapped (kind, projectId). */
data class PushMessage(val title: String, val body: String, val data: Map<String, String> = emptyMap())

enum class PushResult {
    Sent,
    /** The token no longer works (app uninstalled or reinstalled): forget it. */
    TokenGone,
    /** Anything else (Firebase down, no network): try again next time. */
    Failed,
}

fun interface PushSender {
    suspend fun send(token: String, message: PushMessage): PushResult
}

/**
 * Firebase Cloud Messaging (the HTTP v1 API). Needs the Firebase project's service account key
 * (Firebase console → Project settings → Service accounts → Generate new private key), whose path
 * goes in FIREBASE_SERVICE_ACCOUNT. Works for Android, and for iPhones once APNs is set up in Firebase.
 */
class FcmPushSender(serviceAccountFile: Path) : PushSender {
    private val log = LoggerFactory.getLogger(FcmPushSender::class.java)
    private val account = ServiceAccount(serviceAccountFile, "https://www.googleapis.com/auth/firebase.messaging")
    val projectId: String = account.projectId ?: error("The service account file has no project_id")
    private val http = HttpClient.newHttpClient()

    override suspend fun send(token: String, message: PushMessage): PushResult = withContext(Dispatchers.IO) {
        try {
            val response = http.send(
                HttpRequest.newBuilder(URI("https://fcm.googleapis.com/v1/projects/$projectId/messages:send"))
                    .header("Authorization", "Bearer ${account.accessToken()}")
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body(token, message).toString())).build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            resultOf(response.statusCode(), response.body()).also {
                if (it == PushResult.Failed) log.warn("Firebase refused a push ({}): {}", response.statusCode(), response.body().take(300))
            }
        } catch (e: Exception) {
            log.warn("Couldn't send a push: {}", e.message)
            PushResult.Failed
        }
    }

    companion object {
        /** The request: a notification the phone shows by itself, plus data, on the "edits" channel. */
        fun body(token: String, message: PushMessage): JsonObject = buildJsonObject {
            putJsonObject("message") {
                put("token", token)
                putJsonObject("notification") {
                    put("title", message.title)
                    put("body", message.body)
                }
                putJsonObject("data") { message.data.forEach { (k, v) -> put(k, v) } }
                putJsonObject("android") {
                    put("priority", "high")
                    putJsonObject("notification") {
                        put("channel_id", ANDROID_CHANNEL)
                        put("tag", message.data["projectId"] ?: "clipforge")
                    }
                }
                putJsonObject("apns") {
                    putJsonObject("payload") { putJsonObject("aps") { put("sound", "default") } }
                }
            }
        }

        /** 404 UNREGISTERED, or 400 saying the token itself is wrong: the phone is gone. */
        fun resultOf(status: Int, body: String): PushResult {
            if (status == 200) return PushResult.Sent
            val error = runCatching { Json.parseToJsonElement(body).jsonObject["error"]?.jsonObject }.getOrNull()
            val code = error?.get("details")?.jsonArray?.firstNotNullOfOrNull { it.jsonObject["errorCode"]?.jsonPrimitive?.contentOrNull }
            val message = error?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
            return when {
                status == 404 || code == "UNREGISTERED" -> PushResult.TokenGone
                status == 400 && code == "INVALID_ARGUMENT" && "token" in message.lowercase() -> PushResult.TokenGone
                else -> PushResult.Failed
            }
        }

        /** The Android notification channel the app creates ("Finished edits"). */
        const val ANDROID_CHANNEL = "edits"
    }
}
