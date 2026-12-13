package com.clipforge.app.data.remote

/**
 * Keeps the access token the server gave us at login. Later API calls will read it and
 * send it as `Authorization: Bearer <token>`.
 */
interface TokenStore {
    var accessToken: String?
}

/**
 * Keeps the token in memory only, so the user logs in again each time the app starts.
 * Next step: save it securely (Android Keystore-backed storage, iOS Keychain).
 */
class InMemoryTokenStore : TokenStore {
    override var accessToken: String? = null
}
