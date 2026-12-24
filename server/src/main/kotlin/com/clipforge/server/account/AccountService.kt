package com.clipforge.server.account

import com.clipforge.server.auth.AuthService
import com.clipforge.server.auth.PasswordHasher
import com.clipforge.server.auth.RefreshTokenRepository
import com.clipforge.server.auth.UserDto
import com.clipforge.server.auth.UserRepository
import com.clipforge.server.auth.toDto
import com.clipforge.server.db.PasswordResetsTable
import com.clipforge.server.db.query
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.storage.FileStorage
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.time.Clock
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.UUID

@Serializable data class UpdateProfileRequest(val name: String)
@Serializable data class ChangePasswordRequest(val currentPassword: String, val newPassword: String)
@Serializable data class DeleteAccountRequest(val password: String)
@Serializable data class ForgotPasswordRequest(val email: String)
@Serializable data class ResetPasswordRequest(val email: String, val code: String, val newPassword: String)
@Serializable data class MessageResponse(val message: String)
@Serializable data class VerifyEmailRequest(val code: String)

sealed interface AccountResult<out T> {
    data class Success<T>(val value: T) : AccountResult<T>
    data class Invalid(val fieldErrors: Map<String, String>) : AccountResult<Nothing>
    data object WrongPassword : AccountResult<Nothing>
    data object NotFound : AccountResult<Nothing>
}

/**
 * The account screens: change your name or password, delete your account, and the
 * "forgot password" flow (a 6-digit code by email, valid for 30 minutes, 5 tries).
 */
class AccountService(
    private val users: UserRepository,
    private val hasher: PasswordHasher,
    private val refreshTokens: RefreshTokenRepository,
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val db: Database,
    private val mailer: Mailer,
    private val clock: Clock,
    /** Email-verified flag lives here; null in tests that don't need it. */
    private val profiles: ProfileRepository? = null,
) {
    private val log = LoggerFactory.getLogger(AccountService::class.java)
    private val random = SecureRandom()

    suspend fun updateProfile(userId: String, request: UpdateProfileRequest): AccountResult<UserDto> {
        val name = request.name.trim()
        if (name.isEmpty()) return AccountResult.Invalid(mapOf("name" to "Name is required."))
        if (name.length > AuthService.MAX_NAME_LENGTH) return AccountResult.Invalid(mapOf("name" to "Name must be ${AuthService.MAX_NAME_LENGTH} characters or fewer."))
        if (!users.updateName(userId, name)) return AccountResult.NotFound
        return AccountResult.Success(users.findById(userId)!!.toDto())
    }

    suspend fun changePassword(userId: String, request: ChangePasswordRequest): AccountResult<Unit> {
        val user = users.findById(userId) ?: return AccountResult.NotFound
        if (!hasher.verify(request.currentPassword, user.passwordHash)) return AccountResult.WrongPassword
        validateNewPassword(request.newPassword)?.let { return AccountResult.Invalid(mapOf("newPassword" to it)) }
        users.updatePasswordHash(userId, hasher.hash(request.newPassword))
        // Every other phone signed in with the old password is signed out.
        refreshTokens.revokeAllForUser(userId, clock.instant())
        return AccountResult.Success(Unit)
    }

    /** Deletes the account, every project, video, caption and notification, and the files in storage. */
    suspend fun deleteAccount(userId: String, request: DeleteAccountRequest): AccountResult<Unit> {
        val user = users.findById(userId) ?: return AccountResult.NotFound
        if (!hasher.verify(request.password, user.passwordHash)) return AccountResult.WrongPassword
        for (file in media.listForUser(userId)) {
            runCatching { storage.delete(file.storageKey) }.onFailure { log.warn("Couldn't delete {}: {}", file.storageKey, it.message) }
        }
        // Everything else kept per user: thumbnails, filmstrips, joined clips, saved analyses, photos, covers.
        for (folder in USER_FOLDERS) {
            runCatching { storage.deleteFolder("$folder/$userId") }.onFailure { log.warn("Couldn't delete {}/{}: {}", folder, userId, it.message) }
        }
        users.deleteAccount(userId)
        log.info("Deleted account {}", userId)
        return AccountResult.Success(Unit)
    }

    /**
     * Always answers the same way, whether or not the email has an account, so nobody can use
     * this to find out who has one. If it does, a code is emailed.
     */
    suspend fun forgotPassword(request: ForgotPasswordRequest) {
        val user = users.findByEmail(request.email.trim().lowercase()) ?: return
        if (!mayIssue(user.id, PURPOSE_RESET)) return
        val code = issueCode(user.id, PURPOSE_RESET)
        sendCode(
            user.email,
            "Your Clipforge password reset code",
            "Hi ${user.name},\n\nYour code to reset your Clipforge password is: $code\n\n" +
                "It works for 30 minutes. If you didn't ask for this, you can ignore this email.\n",
        )
    }

    suspend fun resetPassword(request: ResetPasswordRequest): AccountResult<Unit> {
        validateNewPassword(request.newPassword)?.let { return AccountResult.Invalid(mapOf("newPassword" to it)) }
        val wrong = AccountResult.Invalid(mapOf("code" to "That code is wrong or has expired. Ask for a new one."))
        val user = users.findByEmail(request.email.trim().lowercase()) ?: return wrong
        if (!useCode(user.id, PURPOSE_RESET, request.code)) return wrong
        users.updatePasswordHash(user.id, hasher.hash(request.newPassword))
        refreshTokens.revokeAllForUser(user.id, clock.instant())
        return AccountResult.Success(Unit)
    }

    /** Emails a 6-digit code that confirms the address belongs to the user (after sign-up, or "send again"). */
    suspend fun sendVerification(userId: String): AccountResult<Unit> {
        val user = users.findById(userId) ?: return AccountResult.NotFound
        if (profiles?.get(userId)?.emailVerified == true) return AccountResult.Success(Unit)
        if (!mayIssue(user.id, PURPOSE_VERIFY)) return AccountResult.Success(Unit)
        val code = issueCode(user.id, PURPOSE_VERIFY)
        sendCode(
            user.email,
            "Confirm your email for Clipforge",
            "Hi ${user.name},\n\nWelcome to Clipforge AI! Your code to confirm this email is: $code\n\n" +
                "Enter it in the app (Profile, or the banner on the home screen). It works for 30 minutes.\n",
        )
        return AccountResult.Success(Unit)
    }

    suspend fun verifyEmail(userId: String, code: String): AccountResult<Unit> {
        users.findById(userId) ?: return AccountResult.NotFound
        if (!useCode(userId, PURPOSE_VERIFY, code)) {
            return AccountResult.Invalid(mapOf("code" to "That code is wrong or has expired. Ask for a new one."))
        }
        profiles?.setEmailVerified(userId, true)
        return AccountResult.Success(Unit)
    }

    /**
     * At most one code a minute and [MAX_CODES_PER_HOUR] an hour per person and purpose, so nobody can
     * flood someone's inbox through "forgot password" (the address limit alone can be dodged), and
     * fresh codes can't be fetched endlessly to keep guessing.
     */
    private suspend fun mayIssue(userId: String, purpose: String): Boolean {
        val now = clock.instant()
        val recent = db.query {
            PasswordResetsTable.selectAll()
                .where {
                    (PasswordResetsTable.userId eq userId) and (PasswordResetsTable.purpose eq purpose) and
                        (PasswordResetsTable.createdAt greater now.minusSeconds(3600).atOffset(ZoneOffset.UTC))
                }
                .map { it[PasswordResetsTable.createdAt].toInstant() }
        }
        val ok = recent.size < MAX_CODES_PER_HOUR && recent.none { it.isAfter(now.minusSeconds(CODE_COOLDOWN_SECONDS)) }
        if (!ok) log.info("Not sending another {} code to {} yet", purpose, userId)
        return ok
    }

    /** Saves a new one-time code (hashed, like a password) and returns it to be emailed. */
    private suspend fun issueCode(userId: String, purpose: String): String {
        val code = (100_000 + random.nextInt(900_000)).toString()
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        db.query {
            PasswordResetsTable.insert {
                it[id] = "rst_" + UUID.randomUUID().toString().replace("-", "")
                it[PasswordResetsTable.userId] = userId
                it[codeHash] = hasher.hash(code)
                it[attempts] = 0
                it[expiresAt] = now.plusSeconds(RESET_TTL_SECONDS).atOffset(ZoneOffset.UTC)
                it[usedAt] = null
                it[createdAt] = now.atOffset(ZoneOffset.UTC)
                it[PasswordResetsTable.purpose] = purpose
            }
        }
        return code
    }

    /** Checks [code] against the newest unused code; right → it's used up and true is returned. 5 wrong tries end it. */
    private suspend fun useCode(userId: String, purpose: String, code: String): Boolean {
        val now = clock.instant()
        val row = db.query {
            PasswordResetsTable.selectAll()
                .where { (PasswordResetsTable.userId eq userId) and (PasswordResetsTable.purpose eq purpose) and PasswordResetsTable.usedAt.isNull() }
                .orderBy(PasswordResetsTable.createdAt to SortOrder.DESC)
                .limit(1)
                .firstOrNull()
        } ?: return false
        val id = row[PasswordResetsTable.id]
        if (row[PasswordResetsTable.expiresAt].toInstant().isBefore(now) || row[PasswordResetsTable.attempts] >= MAX_ATTEMPTS) return false
        if (!hasher.verify(code.trim(), row[PasswordResetsTable.codeHash])) {
            db.query { PasswordResetsTable.update({ PasswordResetsTable.id eq id }) { it[attempts] = row[PasswordResetsTable.attempts] + 1 } }
            return false
        }
        db.query { PasswordResetsTable.update({ PasswordResetsTable.id eq id }) { it[usedAt] = now.atOffset(ZoneOffset.UTC) } }
        return true
    }

    private suspend fun sendCode(to: String, subject: String, body: String) {
        try {
            mailer.send(to, subject, body)
        } catch (e: Exception) {
            log.warn("Couldn't send the email \"{}\": {}", subject, e.message)
        }
    }

    private fun validateNewPassword(password: String): String? = when {
        password.length < AuthService.MIN_PASSWORD_LENGTH -> "Password must be at least ${AuthService.MIN_PASSWORD_LENGTH} characters."
        password.length > AuthService.MAX_PASSWORD_LENGTH -> "Password must be ${AuthService.MAX_PASSWORD_LENGTH} characters or fewer."
        else -> null
    }

    companion object {
        const val RESET_TTL_SECONDS = 30L * 60
        const val MAX_ATTEMPTS = 5

        /** Storage folders that hold files per user (each as "<folder>/<user id>/..."). */
        val USER_FOLDERS = listOf("media", "thumbs", "filmstrip", "sources", "analysis", "avatars", "covers")
        const val CODE_COOLDOWN_SECONDS = 60L
        const val MAX_CODES_PER_HOUR = 5
        const val PURPOSE_RESET = "reset"
        const val PURPOSE_VERIFY = "verify"
    }
}
