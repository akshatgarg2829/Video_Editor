package com.clipforge.server.auth

import kotlinx.coroutines.runBlocking
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Unit tests: the service on its own, with simple fakes instead of real bcrypt and JWT.
 * They run in milliseconds and test only the login rules.
 */
class AuthServiceTest {

    /** "Hashes" by adding a prefix, so tests stay fast and readable. */
    private class FakeHasher : PasswordHasher {
        var verifyCalls = 0
        override fun hash(password: String) = "hashed:$password"
        override fun verify(password: String, hash: String): Boolean {
            verifyCalls++
            return hash == "hashed:$password"
        }
    }

    private class FakeTokens : TokenService {
        override fun createAccessToken(user: User) = AccessToken("token-for-${user.id}", 3600)
    }

    private val refreshRepo = InMemoryRefreshTokenRepository()
    private val refreshTokens = RefreshTokenService(
        refreshRepo, Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC), ttlSeconds = 3600,
    )

    private lateinit var hasher: FakeHasher
    private lateinit var users: InMemoryUserRepository
    private lateinit var service: AuthService

    @BeforeTest
    fun setUp() {
        hasher = FakeHasher()
        users = InMemoryUserRepository(
            listOf(User("u1", "Asha", "asha@clipforge.ai", hasher.hash("correct-horse"))),
        )
        service = AuthService(users, hasher, FakeTokens(), refreshTokens, newUserId = { "usr_new" })
    }

    @Test
    fun `too many wrong passwords lock that email, even with the right password`() = runBlocking<Unit> {
        val locked = AuthService(users, hasher, FakeTokens(), refreshTokens, guard = LoginGuard(maxFailures = 3))
        repeat(3) { assertIs<LoginResult.InvalidCredentials>(locked.login(LoginRequest("asha@clipforge.ai", "wrong"))) }
        assertIs<LoginResult.TooManyAttempts>(locked.login(LoginRequest("asha@clipforge.ai", "correct-horse")))
    }

    @Test
    fun `correct email and password returns a token and the user`() = runBlocking<Unit> {
        val result = service.login(LoginRequest("asha@clipforge.ai", "correct-horse"))

        val success = assertIs<LoginResult.Success>(result)
        assertEquals("token-for-u1", success.response.accessToken)
        assertEquals("Bearer", success.response.tokenType)
        assertEquals(3600, success.response.expiresIn)
        assertEquals(UserDto("u1", "Asha", "asha@clipforge.ai"), success.response.user)
    }

    @Test
    fun `email is matched ignoring case and spaces`() = runBlocking<Unit> {
        val result = service.login(LoginRequest("  Asha@ClipForge.AI ", "correct-horse"))

        assertIs<LoginResult.Success>(result)
    }

    @Test
    fun `wrong password is rejected`() = runBlocking<Unit> {
        val result = service.login(LoginRequest("asha@clipforge.ai", "wrong-password"))

        assertEquals(LoginResult.InvalidCredentials, result)
    }

    @Test
    fun `unknown email gets the same answer as a wrong password`() = runBlocking<Unit> {
        val result = service.login(LoginRequest("nobody@clipforge.ai", "correct-horse"))

        assertEquals(LoginResult.InvalidCredentials, result)
    }

    @Test
    fun `unknown email still runs a password check so timing gives nothing away`() = runBlocking<Unit> {
        service.login(LoginRequest("nobody@clipforge.ai", "whatever"))

        assertEquals(1, hasher.verifyCalls)
    }

    @Test
    fun `empty email and password are reported per field`() = runBlocking<Unit> {
        val result = service.login(LoginRequest("", ""))

        val invalid = assertIs<LoginResult.InvalidInput>(result)
        assertEquals("Email is required.", invalid.fieldErrors["email"])
        assertEquals("Password is required.", invalid.fieldErrors["password"])
    }

    @Test
    fun `badly formed email is rejected before looking anything up`() = runBlocking<Unit> {
        val result = service.login(LoginRequest("not-an-email", "correct-horse"))

        val invalid = assertIs<LoginResult.InvalidInput>(result)
        assertEquals(setOf("email"), invalid.fieldErrors.keys)
        assertEquals(0, hasher.verifyCalls)
    }

    @Test
    fun `password longer than bcrypt can use is rejected`() = runBlocking<Unit> {
        val tooLong = "a".repeat(AuthService.MAX_PASSWORD_LENGTH + 1)

        val result = service.login(LoginRequest("asha@clipforge.ai", tooLong))

        val invalid = assertIs<LoginResult.InvalidInput>(result)
        assertTrue("password" in invalid.fieldErrors)
    }

    // ---------------------------------------------------------------- Sign-up

    private fun register(name: String = "Ravi Kumar", email: String = "ravi@clipforge.ai", password: String = "secret-123") =
        RegisterRequest(name, email, password)

    @Test
    fun `sign-up saves the user and logs them in`() = runBlocking<Unit> {
        val result = service.register(register())

        val success = assertIs<RegisterResult.Success>(result)
        assertEquals(UserDto("usr_new", "Ravi Kumar", "ravi@clipforge.ai"), success.response.user)
        assertEquals("token-for-usr_new", success.response.accessToken)
        // The new account can now log in with the same password.
        assertIs<LoginResult.Success>(service.login(LoginRequest("ravi@clipforge.ai", "secret-123")))
    }

    @Test
    fun `sign-up stores a hash, never the password`() = runBlocking<Unit> {
        val users = InMemoryUserRepository()
        AuthService(users, hasher, FakeTokens(), refreshTokens).register(register())

        assertEquals("hashed:secret-123", users.findByEmail("ravi@clipforge.ai")?.passwordHash)
    }

    @Test
    fun `sign-up trims the name and lowercases the email`() = runBlocking<Unit> {
        val result = service.register(register(name = "  Ravi Kumar ", email = " Ravi@ClipForge.AI "))

        val user = assertIs<RegisterResult.Success>(result).response.user
        assertEquals("Ravi Kumar", user.name)
        assertEquals("ravi@clipforge.ai", user.email)
    }

    @Test
    fun `sign-up with an email that is already used is refused`() = runBlocking<Unit> {
        val result = service.register(register(email = "ASHA@clipforge.ai"))

        assertEquals(RegisterResult.EmailTaken, result)
    }

    @Test
    fun `sign-up reports every invalid field`() = runBlocking<Unit> {
        val result = service.register(register(name = " ", email = "nope", password = "short"))

        val invalid = assertIs<RegisterResult.InvalidInput>(result)
        assertEquals(setOf("name", "email", "password"), invalid.fieldErrors.keys)
        assertEquals("Password must be at least 8 characters.", invalid.fieldErrors["password"])
    }

    @Test
    fun `sign-up refuses a name longer than the database column`() = runBlocking<Unit> {
        val result = service.register(register(name = "a".repeat(AuthService.MAX_NAME_LENGTH + 1)))

        assertTrue("name" in assertIs<RegisterResult.InvalidInput>(result).fieldErrors)
    }

    // ---------------------------------------------------------------- Refresh

    private suspend fun loginAsha() =
        assertIs<LoginResult.Success>(service.login(LoginRequest("asha@clipforge.ai", "correct-horse"))).response

    @Test
    fun `login also returns a refresh token`() = runBlocking<Unit> {
        val response = loginAsha()

        assertTrue(response.refreshToken.length >= 40)
        assertEquals(3600, response.refreshExpiresIn)
        assertEquals(1, refreshRepo.all.size)
    }

    @Test
    fun `a refresh token gives a new access token and a new refresh token`() = runBlocking<Unit> {
        val first = loginAsha()

        val result = assertIs<RefreshResult.Success>(service.refresh(RefreshRequest(first.refreshToken)))

        assertEquals("token-for-u1", result.response.accessToken)
        assertEquals(UserDto("u1", "Asha", "asha@clipforge.ai"), result.response.user)
        assertTrue(result.response.refreshToken != first.refreshToken)
    }

    @Test
    fun `a refresh token for a deleted account is refused`() = runBlocking<Unit> {
        val first = loginAsha()
        users.delete("u1")

        assertEquals(RefreshResult.Invalid, service.refresh(RefreshRequest(first.refreshToken)))
    }

    @Test
    fun `after logout the refresh token no longer works`() = runBlocking<Unit> {
        val first = loginAsha()

        service.logout(RefreshRequest(first.refreshToken))

        assertEquals(RefreshResult.Invalid, service.refresh(RefreshRequest(first.refreshToken)))
    }
}
