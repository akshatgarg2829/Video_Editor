package com.clipforge.server.auth

/**
 * The login rules. It knows nothing about HTTP: it takes a [LoginRequest] and returns a
 * [LoginResult], which makes it easy to unit test.
 */
class AuthService(
    private val users: UserRepository,
    private val passwordHasher: PasswordHasher,
    private val tokens: TokenService,
) {

    // Hash of a throwaway password, made once. Only used to spend the same time as a real check.
    private val dummyHash: String by lazy { passwordHasher.hash("not-a-real-password") }

    suspend fun login(request: LoginRequest): LoginResult {
        // 1. Clean up and validate the input.
        val email = request.email.trim().lowercase()
        val errors = validate(email, request.password)
        if (errors.isNotEmpty()) return LoginResult.InvalidInput(errors)

        // 2. Find the user and check the password.
        val user = users.findByEmail(email)
        if (user == null) {
            // Still run a hash check so "unknown email" takes as long as "wrong password".
            // Otherwise an attacker could time responses to find out which emails exist.
            passwordHasher.verify(request.password, dummyHash)
            return LoginResult.InvalidCredentials
        }
        if (!passwordHasher.verify(request.password, user.passwordHash)) {
            return LoginResult.InvalidCredentials
        }

        // 3. Success: issue an access token.
        val token = tokens.createAccessToken(user)
        return LoginResult.Success(
            LoginResponse(
                accessToken = token.value,
                expiresIn = token.expiresInSeconds,
                user = user.toDto(),
            ),
        )
    }

    private fun validate(email: String, password: String): Map<String, String> = buildMap {
        when {
            email.isEmpty() -> put("email", "Email is required.")
            !EMAIL_REGEX.matches(email) -> put("email", "Enter a valid email address.")
        }
        when {
            password.isEmpty() -> put("password", "Password is required.")
            password.length > MAX_PASSWORD_LENGTH -> put("password", "Password is too long.")
        }
    }

    companion object {
        const val MAX_PASSWORD_LENGTH = 72 // bcrypt only uses the first 72 bytes
        private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
    }
}
