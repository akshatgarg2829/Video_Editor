package com.clipforge.app.platform

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where this phone's push token comes from: the address Firebase gives this app install, which
 * the server sends notifications to. Android: Firebase Cloud Messaging. iPhone: none yet.
 */
interface PushTokenSource {
    /** "android" or "ios", as the server stores it. */
    val platform: String

    /** The current token, or null when push isn't available (no Firebase config, no Play services). */
    suspend fun token(): String?

    object None : PushTokenSource {
        override val platform = "none"
        override suspend fun token(): String? = null
    }
}

/** A tapped notification: which project it was about, and what happened. */
data class PushTarget(val projectId: String?, val kind: String?)

/**
 * Push news from the platform side (Android's messaging service and MainActivity) to the shared
 * app: new tokens to register, and notifications the user tapped.
 */
object PushEvents {
    private val tokens = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val newTokens: SharedFlow<String> = tokens.asSharedFlow()

    /** Firebase gave this install a new token (first start, reinstall, data cleared). */
    fun newToken(token: String) {
        tokens.tryEmit(token)
    }

    private val opened = MutableStateFlow<PushTarget?>(null)
    val openRequests: StateFlow<PushTarget?> = opened.asStateFlow()

    /** The user tapped a notification: the app opens that project. */
    fun open(target: PushTarget) {
        opened.value = target
    }

    /** Hands the tapped notification over once. */
    fun take(): PushTarget? = opened.value.also { opened.value = null }
}
