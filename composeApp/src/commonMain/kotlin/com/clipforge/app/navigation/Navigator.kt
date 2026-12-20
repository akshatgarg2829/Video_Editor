package com.clipforge.app.navigation

import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.clipforge.app.domain.model.EditType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Every destination in the app, with the arguments it needs. */
sealed interface Screen {
    data object Onboarding : Screen
    data object Login : Screen
    data object SignUp : Screen
    data object Dashboard : Screen
    /** [shared]: videos were shared into the app ("Share → Clipforge"); the screen takes them from IncomingShares. */
    data class NewProject(val preset: EditType? = null, val shared: Boolean = false) : Screen
    data class AiSettings(val type: EditType, val mediaId: String, val extraMediaIds: List<String> = emptyList()) : Screen
    data class Processing(val jobId: String) : Screen
    /** Watching the server work on an edit, live. */
    data class Live(val jobId: String) : Screen
    data class Editor(val projectId: String) : Screen
    data class Export(val projectId: String) : Screen
    /** The hand editor (timeline, captions, text, music, versions). */
    data class Studio(val projectId: String) : Screen
    /** Makes a cover picture for YouTube or Instagram. */
    data class Cover(val projectId: String) : Screen
    /** Free vs Pro, and upgrading with Google Play. */
    data object Plans : Screen
    /** Confirm your email with the 6-digit code. */
    data object VerifyEmail : Screen
    /** Default export quality, caption style and language, storage, connected accounts. */
    data object EditingSettings : Screen
    data object Projects : Screen
    data object Reports : Screen
    data object Profile : Screen
    data object Notifications : Screen
    data object Account : Screen
    /** "Forgot password?", starting with the email typed on Login. */
    data class ForgotPassword(val email: String = "") : Screen
    data object Help : Screen
    /** The privacy policy ([privacy] true) or the terms of use. */
    data class Legal(val privacy: Boolean) : Screen
}

/** Bottom-navigation tabs. */
enum class Tab(val screen: Screen) {
    Home(Screen.Dashboard),
    Projects(Screen.Projects),
    Reports(Screen.Reports),
    Profile(Screen.Profile),
    ;

    companion object {
        fun of(screen: Screen): Tab? = entries.firstOrNull { it.screen == screen }
    }
}

/**
 * One screen on the back stack. It owns a [ViewModelStore], so a screen's
 * ViewModels live exactly as long as the screen is on the stack and are
 * cleared when it is popped.
 */
class BackStackEntry internal constructor(val id: Long, val screen: Screen) : ViewModelStoreOwner {
    override val viewModelStore: ViewModelStore = ViewModelStore()
}

/**
 * A small, dependency-free back-stack navigator shared by Android and iOS.
 * It is plain Kotlin (StateFlow, no Compose), so it is unit-tested directly.
 */
class Navigator(start: Screen) {
    private var nextId = 0L
    private val _backStack = MutableStateFlow(listOf(entry(start)))
    val backStack: StateFlow<List<BackStackEntry>> = _backStack.asStateFlow()

    val current: BackStackEntry get() = _backStack.value.last()
    val canGoBack: Boolean get() = _backStack.value.size > 1

    fun push(screen: Screen) {
        _backStack.value = _backStack.value + entry(screen)
    }

    /** Returns false when already at the root. */
    fun back(): Boolean {
        val stack = _backStack.value
        if (stack.size <= 1) return false
        _backStack.value = stack.dropLast(1)
        stack.last().viewModelStore.clear()
        return true
    }

    /** Clears history and starts again at [screen], e.g. after login or logout. */
    fun reset(screen: Screen) {
        val old = _backStack.value
        _backStack.value = listOf(entry(screen))
        old.forEach { it.viewModelStore.clear() }
    }

    /**
     * Tabs keep Home at the root, so Back from any tab returns to the dashboard.
     * The dashboard entry (and its ViewModel) is reused when it is already the root.
     */
    fun selectTab(tab: Tab) {
        val stack = _backStack.value
        val root = stack.first().takeIf { it.screen == Screen.Dashboard } ?: entry(Screen.Dashboard)
        val newStack = if (tab == Tab.Home) listOf(root) else listOf(root, entry(tab.screen))
        _backStack.value = newStack
        stack.filter { it !in newStack }.forEach { it.viewModelStore.clear() }
    }

    /** Replaces the current screen, e.g. Processing → Editor, so Back skips the finished step. */
    fun replace(screen: Screen) {
        val stack = _backStack.value
        _backStack.value = stack.dropLast(1) + entry(screen)
        stack.last().viewModelStore.clear()
    }

    /** Releases every screen's ViewModels; call when the app's root is destroyed. */
    fun clear() {
        _backStack.value.forEach { it.viewModelStore.clear() }
    }

    private fun entry(screen: Screen) = BackStackEntry(nextId++, screen)
}
