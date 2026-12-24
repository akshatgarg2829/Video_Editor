package com.clipforge.server.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AppConfigTest {
    private val strong = "x".repeat(40)

    @Test
    fun `on your PC the server listens only to this computer and keeps the demo account`() {
        val c = AppConfig.fromEnvironment(emptyMap())
        assertEquals("127.0.0.1", c.host)
        assertTrue(c.demoAccount)
        assertEquals(AppConfig.DEV_JWT_SECRET, c.jwt.secret)
    }

    @Test
    fun `the public development secret is refused when other computers can reach the server`() {
        assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(mapOf("HOST" to "0.0.0.0")) }
        assertEquals("0.0.0.0", AppConfig.fromEnvironment(mapOf("HOST" to "0.0.0.0", "JWT_SECRET" to strong)).host)
    }

    @Test
    fun `production needs a long secret, has no demo account and no test billing`() {
        assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(mapOf("APP_ENV" to "production")) }
        assertFailsWith<IllegalStateException> { AppConfig.fromEnvironment(mapOf("APP_ENV" to "production", "JWT_SECRET" to "short")) }
        assertFailsWith<IllegalStateException> {
            AppConfig.fromEnvironment(mapOf("APP_ENV" to "production", "JWT_SECRET" to strong, "BILLING_TEST_MODE" to "true"))
        }
        val c = AppConfig.fromEnvironment(mapOf("APP_ENV" to "production", "JWT_SECRET" to strong))
        assertFalse(c.demoAccount)
        assertEquals("0.0.0.0", c.host)
    }

    @Test
    fun `behind a proxy the forwarded address can be trusted on request`() {
        assertFalse(AppConfig.fromEnvironment(emptyMap()).loginRateLimit.trustProxy)
        assertTrue(AppConfig.fromEnvironment(mapOf("TRUST_PROXY" to "true")).loginRateLimit.trustProxy)
    }
}
