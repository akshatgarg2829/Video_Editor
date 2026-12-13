package com.clipforge.app.data.remote

/**
 * Where the Clipforge API (the `server/` module) runs.
 *
 * Start it on your computer with `./gradlew :server:run`, then:
 * - Android emulator: [ANDROID_EMULATOR]. The emulator reaches your computer at 10.0.2.2.
 * - iOS simulator: [LOCALHOST]. The simulator shares your Mac's network.
 * - Real Android phone: [LOCALHOST], after running `adb reverse tcp:8080 tcp:8080` on your
 *   computer. That forwards the phone's port 8080 to your computer over the debugging connection.
 *   ClipforgeApplication picks between the emulator and phone address automatically.
 */
object ApiConfig {
    const val ANDROID_EMULATOR = "http://10.0.2.2:8080"
    const val LOCALHOST = "http://localhost:8080"

    /** Prefix of every API path, matching the server's routes. */
    const val API_PREFIX = "api/v1"
}
