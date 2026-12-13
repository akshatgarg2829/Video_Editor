package com.clipforge.server.auth

import at.favre.lib.crypto.bcrypt.BCrypt

/**
 * Turns passwords into hashes and checks them.
 *
 * We never store the password itself, only a bcrypt hash of it. bcrypt is slow on
 * purpose and adds a random "salt", so a leaked database is very hard to crack.
 */
interface PasswordHasher {
    fun hash(password: String): String
    fun verify(password: String, hash: String): Boolean
}

class BCryptPasswordHasher(private val cost: Int = 12) : PasswordHasher {

    override fun hash(password: String): String =
        BCrypt.withDefaults().hashToString(cost, password.toCharArray())

    override fun verify(password: String, hash: String): Boolean =
        BCrypt.verifyer().verify(password.toCharArray(), hash).verified
}
