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
        val code = (100_000 + random.nextInt(900_000)).toString()
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        db.query {
            PasswordResetsTable.insert {
                it[id] = "rst_" + UUID.randomUUID().toString().replace("-", "")
                it[PasswordResetsTable.userId] = user.id
                it[codeHash] = hasher.hash(code)
                it[attempts] = 0
                it[expiresAt] = now.plusSeconds(RESET_TTL_SECONDS).atOffset(ZoneOffset.UTC)
                it[usedAt] = null
                it[createdAt] = now.atOffset(ZoneOffset.UTC)
            }
        }
        try {
            mailer.send(
                user.email,
                "Your Clipforge password reset code",
                "Hi ${user.name},\n\nYour code to reset your Clipforge password is: $code\n\n" +
                    "It works for 30 minutes. If you didn't ask for this, you can ignore this email.\n",
            )
        } catch (e: Exception) {
            log.warn("Couldn't send the reset email: {}", e.message)
        }
    }

    suspend fun resetPassword(request: ResetPasswordRequest): AccountResult<Unit> {
        validateNewPassword(request.newPassword)?.let { return AccountResult.Invalid(mapOf("newPassword" to it)) }
        val wrong = AccountResult.Invalid(mapOf("code" to "That code is wrong or has expired. Ask for a new one."))
        val user = users.findByEmail(request.email.trim().lowercase()) ?: return wrong
        val now = clock.instant()
        val reset = db.query {
            PasswordResetsTable.selectAll()
                .where { (PasswordResetsTable.userId eq user.id) and PasswordResetsTable.usedAt.isNull() }
                .orderBy(PasswordResetsTable.createdAt to SortOrder.DESC)
                .limit(1)
                .firstOrNull()
        } ?: return wrong
        val id = reset[PasswordResetsTable.id]
        if (reset[PasswordResetsTable.expiresAt].toInstant().isBefore(now) || reset[PasswordResetsTable.attempts] >= MAX_ATTEMPTS) return wrong
        if (!hasher.verify(request.code.trim(), reset[PasswordResetsTable.codeHash])) {
            db.query { PasswordResetsTable.update({ PasswordResetsTable.id eq id }) { it[attempts] = reset[PasswordResetsTable.attempts] + 1 } }
            return wrong
        }
        db.query { PasswordResetsTable.update({ PasswordResetsTable.id eq id }) { it[usedAt] = now.atOffset(ZoneOffset.UTC) } }
        users.updatePasswordHash(user.id, hasher.hash(request.newPassword))
        refreshTokens.revokeAllForUser(user.id, now)
        return AccountResult.Success(Unit)
    }

    private fun validateNewPassword(password: String): String? = when {
        password.length < AuthService.MIN_PASSWORD_LENGTH -> "Password must be at least ${AuthService.MIN_PASSWORD_LENGTH} characters."
        password.length > AuthService.MAX_PASSWORD_LENGTH -> "Password must be ${AuthService.MAX_PASSWORD_LENGTH} characters or fewer."
        else -> null
    }

    companion object {
        const val RESET_TTL_SECONDS = 30L * 60
        const val MAX_ATTEMPTS = 5
    }
}
