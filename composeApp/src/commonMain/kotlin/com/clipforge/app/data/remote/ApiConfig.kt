package com.clipforge.app.data.remote

/**
 * Where the Clipforge API (the `server/` module) runs.
 *
 * Start it on your computer with `./gradlew :server:run`, then:
 * - Android emulator: [ANDROID_EMULATOR]. The emulator reaches your computer at 10.0.2.2.
 * - iOS simulator: [LOCALHOST]. The simulator shares your Mac's network.
 * - Real phone: your computer's Wi-Fi address, e.g. "http://192.168.1.20:8080". The phone
 *   must be on the same Wi-Fi, and on Android that address must also be added to
 *   `res/xml/network_security_config.xml`.
 */
object ApiConfig {
    const val ANDROID_EMULATOR = "http://10.0.2.2:8080"
    const val LOCALHOST = "http://localhost:8080"

    /** Prefix of every API path, matching the server's routes. */
    const val API_PREFIX = "api/v1"
}
