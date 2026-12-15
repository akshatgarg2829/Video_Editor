package com.clipforge.app

import androidx.compose.ui.window.ComposeUIViewController
import com.clipforge.app.data.IosVideoFileReader
import com.clipforge.app.data.KeychainSessionStore
import com.clipforge.app.data.remote.ApiConfig
import com.clipforge.app.di.AppContainer

/** One container for the app's lifetime. The simulator reaches the Mac's server at localhost. */
private val container by lazy {
    AppContainer(apiBaseUrl = ApiConfig.LOCALHOST, sessionStore = KeychainSessionStore(), videoFileReader = IosVideoFileReader())
}

fun MainViewController() = ComposeUIViewController { App(container) }
