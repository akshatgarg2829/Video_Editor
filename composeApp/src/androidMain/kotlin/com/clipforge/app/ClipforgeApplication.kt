package com.clipforge.app

import android.app.Application
import com.clipforge.app.data.remote.ApiConfig
import com.clipforge.app.di.AppContainer

/** Holds the app-wide [AppContainer] so repositories outlive activity recreation. */
class ClipforgeApplication : Application() {
    // The emulator reaches the server on your computer at 10.0.2.2. For a real phone,
    // put your computer's Wi-Fi address here (see ApiConfig).
    val container: AppContainer by lazy { AppContainer(apiBaseUrl = ApiConfig.ANDROID_EMULATOR) }
}
