package com.clipforge.app

import android.app.Application
import android.os.Build
import com.clipforge.app.data.AndroidSessionStore
import com.clipforge.app.data.AndroidGallerySaver
import com.clipforge.app.data.AndroidVideoFileReader
import com.clipforge.app.data.remote.ApiConfig
import com.clipforge.app.data.upload.WorkManagerUploadQueue
import com.clipforge.app.di.AppContainer

/** Holds the app-wide [AppContainer] so repositories outlive activity recreation. */
class ClipforgeApplication : Application() {
    val container: AppContainer by lazy {
        AppContainer(
            apiBaseUrl = apiBaseUrl(),
            sessionStore = AndroidSessionStore(this),
            videoFileReader = AndroidVideoFileReader(this),
            gallerySaver = AndroidGallerySaver(this),
            // Uploads run in WorkManager, so they finish even if the app is closed.
            uploadQueueFactory = { WorkManagerUploadQueue(this) },
            pushTokenSource = com.clipforge.app.push.FirebasePushTokens(this),
        )
    }

    override fun onCreate() {
        super.onCreate()
        // The channel the server's pushes go to must exist before the first one arrives.
        com.clipforge.app.push.PushNotifications.createChannel(this)
    }

    /**
     * Emulator: 10.0.2.2 is the emulator's name for your computer.
     * Real phone: localhost, forwarded to your computer over USB/wireless debugging with
     * `adb reverse tcp:8080 tcp:8080` (run it once each time the phone connects).
     */
    private fun apiBaseUrl(): String =
        if (isEmulator()) ApiConfig.ANDROID_EMULATOR else ApiConfig.LOCALHOST

    private fun isEmulator(): Boolean =
        Build.FINGERPRINT.startsWith("generic") ||
            Build.FINGERPRINT.contains("emulator") ||
            Build.HARDWARE.contains("goldfish") ||
            Build.HARDWARE.contains("ranchu") ||
            Build.PRODUCT.contains("sdk")
}
