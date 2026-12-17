package com.clipforge.server.account

import com.clipforge.server.auth.UserDto
import com.clipforge.server.auth.UserRepository
import com.clipforge.server.auth.toDto
import com.clipforge.server.jobs.JobKind
import com.clipforge.server.jobs.JobRepository
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.storage.FileStorage
import kotlinx.serialization.Serializable
import java.nio.file.Files
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlin.math.ceil

/** Reply to `GET /api/v1/me/profile`: everything the Profile and Account screens show. */
@Serializable
data class ProfileDto(
    val user: UserDto,
    val emailVerified: Boolean,
    /** A link to the profile photo (works for an hour), or null for initials. */
    val avatarUrl: String? = null,
    val plan: Plan,
    val planLabel: String,
    val planExpiresAt: String? = null,
    val minutesUsed: Int,
    val minutesTotal: Int,
    val storageBytes: Long,
    val storageFiles: Int,
    val storageLimitGb: Int,
    val googleLinked: Boolean,
    val settings: UserSettings,
    /** Caption fixes are kept as training data for this account (TRAINING_COLLECT_EMAILS). */
    val trainingEnabled: Boolean = false,
)

/**
 * How many minutes of footage a user has had edited by AI this month, and whether one more video
 * fits in their plan. Each video counts once a month, however many times it's re-edited.
 */
class UsageMeter(
    private val jobs: JobRepository,
    private val media: MediaRepository,
    private val profiles: ProfileRepository,
    private val clock: Clock,
) {
    suspend fun plan(userId: String): Plan = profiles.get(userId)?.activePlan(clock.instant()) ?: Plan.Free

    suspend fun minutesUsed(userId: String): Int {
        val monthStart = LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC)
        val seconds = jobs.listForUser(userId, monthStart)
            .filter { it.kind == JobKind.Edit && it.status != JobStatus.Failed && it.status != JobStatus.Cancelled }
            .distinctBy { it.mediaId }
            .sumOf { job -> (listOf(job.mediaId) + job.options.extraMediaIds).sumOf { media.find(userId, it)?.durationSeconds ?: 0 } }
        return ceil(seconds / 60.0).toInt()
    }

    /** True when [mediaId] was already edited this month (re-edits of it are free). */
    suspend fun counted(userId: String, mediaId: String): Boolean {
        val monthStart = LocalDate.now(clock.withZone(ZoneOffset.UTC)).withDayOfMonth(1).atStartOfDay().toInstant(ZoneOffset.UTC)
        return jobs.listForUser(userId, monthStart).any { it.kind == JobKind.Edit && it.mediaId == mediaId && it.status != JobStatus.Failed && it.status != JobStatus.Cancelled }
    }

    /** True when editing [addSeconds] more footage stays within this month's minutes. */
    suspend fun allows(userId: String, mediaId: String, addSeconds: Int): Boolean {
        if (counted(userId, mediaId)) return true
        return minutesUsed(userId) + ceil(addSeconds / 60.0).toInt() <= plan(userId).monthlyMinutes
    }
}

sealed interface AvatarResult {
    data class Success(val profile: ProfileDto) : AvatarResult
    data class Invalid(val message: String) : AvatarResult
}

/** The signed-in user's own profile: photo, plan, storage and settings. */
class MeService(
    private val users: UserRepository,
    private val profiles: ProfileRepository,
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val usage: UsageMeter,
    private val clock: Clock,
    private val linkTtlSeconds: Long,
    private val trainingEnabled: suspend (userId: String) -> Boolean = { false },
) {
    suspend fun profile(userId: String): ProfileDto? {
        val user = users.findById(userId) ?: return null
        val extras = profiles.get(userId) ?: return null
        val plan = extras.activePlan(clock.instant())
        val files = media.listForUser(userId)
        return ProfileDto(
            user = user.toDto(),
            emailVerified = extras.emailVerified,
            avatarUrl = extras.avatarKey?.let { storage.presignDownload(it, "image/jpeg", clock.instant().plusSeconds(linkTtlSeconds)) },
            plan = plan,
            planLabel = plan.label,
            planExpiresAt = extras.planExpiresAt?.takeIf { plan == Plan.Pro }?.toString(),
            minutesUsed = usage.minutesUsed(userId),
            minutesTotal = plan.monthlyMinutes,
            storageBytes = files.sumOf { it.sizeBytes },
            storageFiles = files.size,
            storageLimitGb = plan.storageGb,
            googleLinked = extras.googleSub != null,
            settings = extras.settings,
            trainingEnabled = trainingEnabled(userId),
        )
    }

    suspend fun settings(userId: String): UserSettings? = profiles.get(userId)?.settings

    suspend fun updateSettings(userId: String, settings: UserSettings): UserSettings? {
        val clean = settings.validated()
        return if (profiles.setSettings(userId, clean)) clean else null
    }

    /** Saves a new profile photo (JPEG, PNG or WebP, up to 5 MB) and removes the old one. */
    suspend fun setAvatar(userId: String, bytes: ByteArray, contentType: String): AvatarResult {
        val type = contentType.substringBefore(';').trim().lowercase()
        if (type !in AVATAR_TYPES) return AvatarResult.Invalid("Choose a JPEG, PNG or WebP picture.")
        if (bytes.isEmpty() || bytes.size > MAX_AVATAR_BYTES) return AvatarResult.Invalid("The picture must be smaller than 5 MB.")
        val old = profiles.get(userId)?.avatarKey
        val key = "avatars/$userId/" + UUID.randomUUID().toString().replace("-", "")
        val file = Files.createTempFile("avatar", null)
        try {
            Files.write(file, bytes)
            storage.upload(key, file, type)
        } finally {
            Files.deleteIfExists(file)
        }
        profiles.setAvatar(userId, key)
        old?.let { runCatching { storage.delete(it) } }
        return AvatarResult.Success(profile(userId)!!)
    }

    suspend fun removeAvatar(userId: String): ProfileDto? {
        profiles.get(userId)?.avatarKey?.let { runCatching { storage.delete(it) } }
        profiles.setAvatar(userId, null)
        return profile(userId)
    }

    companion object {
        const val MAX_AVATAR_BYTES = 5 * 1024 * 1024
        val AVATAR_TYPES = setOf("image/jpeg", "image/png", "image/webp")
    }
}

