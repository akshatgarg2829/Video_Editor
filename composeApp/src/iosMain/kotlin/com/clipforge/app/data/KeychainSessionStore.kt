package com.clipforge.app.data

import com.clipforge.app.data.remote.StringSessionStore
import com.russhwolf.settings.ExperimentalSettingsImplementation
import com.russhwolf.settings.KeychainSettings

/**
 * Saves the login in the iOS Keychain, Apple's encrypted storage for passwords and tokens.
 * Only this app can read its Keychain items.
 */
@OptIn(ExperimentalSettingsImplementation::class)
class KeychainSessionStore : StringSessionStore() {

    private val keychain = KeychainSettings(service = "com.clipforge.app")

    override fun readString(): String? = keychain.getStringOrNull(KEY_SESSION)

    override fun writeString(value: String) = keychain.putString(KEY_SESSION, value)

    override fun deleteString() = keychain.remove(KEY_SESSION)

    private companion object {
        const val KEY_SESSION = "session"
    }
}
