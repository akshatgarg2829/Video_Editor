package com.clipforge.server.auth

import kotlinx.coroutines.runBlocking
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

    private lateinit var hasher: FakeHasher
    private lateinit var service: AuthService

    @BeforeTest
    fun setUp() {
        hasher = FakeHasher()
        val users = InMemoryUserRepository(
            listOf(User("u1", "Asha", "asha@clipforge.ai", hasher.hash("correct-horse"))),
        )
        service = AuthService(users, hasher, FakeTokens())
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
}
