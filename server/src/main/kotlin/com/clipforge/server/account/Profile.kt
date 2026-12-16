package com.clipforge.server.account

import com.clipforge.server.db.UsersTable
import com.clipforge.server.db.query
import com.clipforge.server.engine.CaptionStyle
import com.clipforge.server.engine.OutputQuality
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.ZoneOffset

/** Free or Pro, and how many minutes of footage each may have edited by AI per month. */
@Serializable
enum class Plan(val dbValue: String, val label: String, val monthlyMinutes: Int, val storageGb: Int, val maxQuality: OutputQuality) {
    @SerialName("free") Free("free", "Free plan", 120, 10, OutputQuality.FullHD),
    @SerialName("pro") Pro("pro", "Pro", 1500, 200, OutputQuality.UltraHD),
    ;

    companion object {
        fun fromDb(v: String?) = entries.firstOrNull { it.dbValue == v } ?: Free
    }
}

/**
 * The user's choices on the Profile screen. Stored as one small JSON text on the user, so a new
 * setting is just a new field here (older rows simply get its default).
 */
@Serializable
data class UserSettings(
    /** Email me when an edit or export is ready (or fails). */
    val emailNotifications: Boolean = true,
    /** Push notifications on the phone (the app reads this too). */
    val pushNotifications: Boolean = true,
    val wifiOnlyUploads: Boolean = true,
    val defaultQuality: OutputQuality = OutputQuality.FullHD,
    val defaultFps: Int = 30,
    val captionStyle: CaptionStyle = CaptionStyle.Auto,
    /** "auto" (detect), or a language code such as "en" or "hi" for speech-to-text. */
    val captionLanguage: String = "auto",
    /** The first-use tips were dismissed. */
    val onboardingDone: Boolean = false,
) {
    fun validated(): UserSettings = copy(
        defaultFps = if (defaultFps == 60) 60 else 30,
        captionLanguage = captionLanguage.lowercase().takeIf { it == "auto" || Regex("[a-z]{2}").matches(it) } ?: "auto",
    )

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        fun decode(text: String?): UserSettings =
            text?.takeIf { it.isNotBlank() }?.let { runCatching { json.decodeFromString(serializer(), it) }.getOrNull() } ?: UserSettings()

        fun encode(settings: UserSettings): String = json.encodeToString(serializer(), settings)
    }
}

/** Everything about an account besides name, email and password. */
data class AccountExtras(
    val emailVerified: Boolean,
    val avatarKey: String?,
    val plan: Plan,
    val planExpiresAt: Instant?,
    val googleSub: String?,
    val settings: UserSettings,
) {
    /** Pro only counts while the subscription hasn't run out. */
    fun activePlan(now: Instant): Plan = if (plan == Plan.Pro && (planExpiresAt == null || planExpiresAt.isAfter(now))) Plan.Pro else Plan.Free
}

interface ProfileRepository {
    suspend fun get(userId: String): AccountExtras?
    suspend fun setSettings(userId: String, settings: UserSettings): Boolean
    suspend fun setEmailVerified(userId: String, verified: Boolean): Boolean
    suspend fun setAvatar(userId: String, key: String?): Boolean
    suspend fun setPlan(userId: String, plan: Plan, expiresAt: Instant?): Boolean
    suspend fun findByGoogleSub(sub: String): String?
    suspend fun linkGoogle(userId: String, sub: String): Boolean
}

class DatabaseProfileRepository(private val db: Database) : ProfileRepository {
    override suspend fun get(userId: String): AccountExtras? = db.query {
        UsersTable.selectAll().where { UsersTable.id eq userId }.map { it.toExtras() }.singleOrNull()
    }

    override suspend fun setSettings(userId: String, settings: UserSettings) = set(userId) { it[UsersTable.settings] = UserSettings.encode(settings) }
    override suspend fun setEmailVerified(userId: String, verified: Boolean) = set(userId) { it[UsersTable.emailVerified] = verified }
    override suspend fun setAvatar(userId: String, key: String?) = set(userId) { it[UsersTable.avatarKey] = key }
    override suspend fun setPlan(userId: String, plan: Plan, expiresAt: Instant?) = set(userId) {
        it[UsersTable.plan] = plan.dbValue
        it[UsersTable.planExpiresAt] = expiresAt?.atOffset(ZoneOffset.UTC)
    }

    override suspend fun findByGoogleSub(sub: String): String? = db.query {
        UsersTable.selectAll().where { UsersTable.googleSub eq sub }.map { it[UsersTable.id] }.singleOrNull()
    }

    override suspend fun linkGoogle(userId: String, sub: String) = set(userId) {
        it[UsersTable.googleSub] = sub
        it[UsersTable.emailVerified] = true // Google has checked the address
    }

    private suspend fun set(userId: String, body: UsersTable.(org.jetbrains.exposed.v1.core.statements.UpdateStatement) -> Unit): Boolean = db.query {
        UsersTable.update({ UsersTable.id eq userId }, body = body) == 1
    }

    private fun ResultRow.toExtras() = AccountExtras(
        emailVerified = this[UsersTable.emailVerified],
        avatarKey = this[UsersTable.avatarKey],
        plan = Plan.fromDb(this[UsersTable.plan]),
        planExpiresAt = this[UsersTable.planExpiresAt]?.toInstant(),
        googleSub = this[UsersTable.googleSub],
        settings = UserSettings.decode(this[UsersTable.settings]),
    )
}
