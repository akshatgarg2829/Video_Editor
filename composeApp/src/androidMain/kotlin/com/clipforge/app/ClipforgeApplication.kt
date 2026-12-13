package com.clipforge.app

import android.app.Application
import com.clipforge.app.di.AppContainer

/** Holds the app-wide [AppContainer] so repositories outlive activity recreation. */
class ClipforgeApplication : Application() {
    val container: AppContainer by lazy { AppContainer() }
}
