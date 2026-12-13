package com.clipforge.app

import androidx.compose.ui.window.ComposeUIViewController
import com.clipforge.app.di.AppContainer

/** One container for the app's lifetime. */
private val container by lazy { AppContainer() }

fun MainViewController() = ComposeUIViewController { App(container) }
