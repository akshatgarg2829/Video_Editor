package com.clipforge.server.auth

import java.util.UUID

/**
 * The login and sign-up rules. It knows nothing about HTTP: it takes a request object and
 * returns a result object, which makes it easy to unit test.
 */
class AuthService(
    private val users: UserRepository,
    private val passwordHasher: PasswordHasher,
    private val tokens: TokenService,
    private val refreshTokens: RefreshTokenService,
    /** Makes ids for new users, e.g. "usr_3f2a9c...". Tests can pass a fixed one. */
    private val newUserId: () -> String = { "usr_" + UUID.randomUUID().toString().replace("-", "") },
    /** Counts wrong passwords per email, so one account can't be guessed at from many addresses. */
    private val guard: LoginGuard = LoginGuard(),
) {

    // Hash of a throwaway password, made once. Only used to spend the same time as a real check.
    private val dummyHash: String by lazy { passwordHasher.hash("not-a-real-password") }

    // ------------------------------------------------------------------ Login

    suspend fun login(request: LoginRequest): LoginResult {
        // 1. Clean up and validate the input.
        val email = request.email.trim().lowercase()
        val errors = buildMap {
            validateEmail(email)?.let { put("email", it) }
            when {
                request.password.isEmpty() -> put("password", "Password is required.")
                request.password.length > MAX_PASSWORD_LENGTH -> put("password", "Password is too long.")
            }
        }
        if (errors.isNotEmpty()) return LoginResult.InvalidInput(errors)
        if (guard.isLocked(email)) return LoginResult.TooManyAttempts

        // 2. Find the user and check the password.
        val user = users.findByEmail(email)
        if (user == null) {
            // Still run a hash check so "unknown email" takes as long as "wrong password".
            // Otherwise an attacker could time responses to find out which emails exist.
            passwordHasher.verify(request.password, dummyHash)
            guard.failed(email)
            return LoginResult.InvalidCredentials
        }
        if (!passwordHasher.verify(request.password, user.passwordHash)) {
            guard.failed(email)
            return LoginResult.InvalidCredentials
        }
        guard.succeeded(email)

        // 3. Success: issue an access token and start a new refresh-token family.
        return LoginResult.Success(signedInResponse(user, refreshTokens.issueNew(user.id)))
    }

    // ---------------------------------------------------------------- Sign-up

    suspend fun register(request: RegisterRequest): RegisterResult {
        // 1. Clean up and validate the input.
        val name = request.name.trim()
        val email = request.email.trim().lowercase()
        val errors = buildMap {
            when {
                name.isEmpty() -> put("name", "Name is required.")
                name.length > MAX_NAME_LENGTH -> put("name", "Name must be $MAX_NAME_LENGTH characters or fewer.")
            }
            validateEmail(email)?.let { put("email", it) }
            when {
                request.password.length < MIN_PASSWORD_LENGTH ->
                    put("password", "Password must be at least $MIN_PASSWORD_LENGTH characters.")
                request.password.length > MAX_PASSWORD_LENGTH ->
                    put("password", "Password must be $MAX_PASSWORD_LENGTH characters or fewer.")
            }
        }
        if (errors.isNotEmpty()) return RegisterResult.InvalidInput(errors)

        // 2. Quick check for an existing account (the database also enforces this, see below).
        if (users.findByEmail(email) != null) return RegisterResult.EmailTaken

        // 3. Save the user with a hashed password, never the password itself.
        val user = try {
            users.create(
                User(
                    id = newUserId(),
                    name = name,
                    email = email,
                    passwordHash = passwordHasher.hash(request.password),
                ),
            )
        } catch (e: EmailAlreadyRegisteredException) {
            // Two sign-ups with the same email at the same moment: the database let only one in.
            return RegisterResult.EmailTaken
        }

        // 4. Log the new user in straight away.
        return RegisterResult.Success(signedInResponse(user, refreshTokens.issueNew(user.id)))
    }

    // ---------------------------------------------------------------- Google

    /**
     * Signs in with a Google account Google has already vouched for. The same Google account
     * always finds the same user; an existing account with the same (verified) email is linked;
     * otherwise a new account is made, with a random password nobody knows ("forgot password"
     * can set a real one later).
     */
    suspend fun signInWithGoogle(identity: com.clipforge.server.account.GoogleIdentity, profiles: com.clipforge.server.account.ProfileRepository): LoginResult {
        val linked = profiles.findByGoogleSub(identity.sub)?.let { users.findById(it) }
        val user = linked ?: run {
            if (!identity.emailVerified) return LoginResult.InvalidCredentials
            val existing = users.findByEmail(identity.email)
            if (existing != null && profiles.get(existing.id)?.emailVerified != true) {
                // Nobody had proved owning this address, so whoever signed up with it may not be its
                // owner. Google has just proved it, so the account becomes the owner's: the old password
                // stops working and every device signed in with it is signed out. Otherwise someone could
                // sign up first with another person's email and keep a way into their account.
                users.updatePasswordHash(existing.id, passwordHasher.hash(UUID.randomUUID().toString() + UUID.randomUUID()))
                refreshTokens.revokeAll(existing.id)
            }
            val user = existing ?: try {
                users.create(
                    User(
                        id = newUserId(),
                        name = (identity.name?.trim()?.takeIf { it.isNotEmpty() } ?: identity.email.substringBefore('@')).take(MAX_NAME_LENGTH),
                        email = identity.email,
                        passwordHash = passwordHasher.hash(UUID.randomUUID().toString() + UUID.randomUUID()),
                    ),
                )
            } catch (e: EmailAlreadyRegisteredException) {
                users.findByEmail(identity.email) ?: return LoginResult.InvalidCredentials
            }
            profiles.linkGoogle(user.id, identity.sub)
            user
        }
        return LoginResult.Success(signedInResponse(user, refreshTokens.issueNew(user.id)))
    }

    // ---------------------------------------------------------------- Refresh and logout

    /**
     * Swaps a refresh token for a new access token and a new refresh token, without a password.
     * The old refresh token stops working (rotation, see [RefreshTokenService]).
     */
    suspend fun refresh(request: RefreshRequest): RefreshResult {
        val rotated = refreshTokens.rotate(request.refreshToken.trim())
        if (rotated !is RefreshTokenService.RotateResult.Success) return RefreshResult.Invalid

        // The account may have been deleted since the token was issued.
        val user = users.findById(rotated.userId) ?: return RefreshResult.Invalid
        return RefreshResult.Success(signedInResponse(user, rotated.next))
    }

    /** Ends this device's login. The access token still works until it expires (at most 1 hour). */
    suspend fun logout(request: RefreshRequest) = refreshTokens.revoke(request.refreshToken.trim())

    // ---------------------------------------------------------------- Current user

    /**
     * The user a valid token belongs to, or null if that account no longer exists.
     * The token itself was already checked by the Authentication plugin before we get here.
     */
    suspend fun currentUser(userId: String): UserDto? = users.findById(userId)?.toDto()

    // ---------------------------------------------------------------- Helpers

    private fun signedInResponse(user: User, refresh: RefreshTokenService.Issued): LoginResponse {
        val token = tokens.createAccessToken(user)
        return LoginResponse(
            accessToken = token.value,
            expiresIn = token.expiresInSeconds,
            refreshToken = refresh.token,
            refreshExpiresIn = refresh.expiresInSeconds,
            user = user.toDto(),
        )
    }

    private fun validateEmail(email: String): String? = when {
        email.isEmpty() -> "Email is required."
        email.length > MAX_EMAIL_LENGTH || !EMAIL_REGEX.matches(email) -> "Enter a valid email address."
        else -> null
    }

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
        const val MAX_PASSWORD_LENGTH = 72 // bcrypt only uses the first 72 bytes
        const val MAX_NAME_LENGTH = 100    // matches users.name VARCHAR(100)
        const val MAX_EMAIL_LENGTH = 254   // matches users.email VARCHAR(254)
        private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
