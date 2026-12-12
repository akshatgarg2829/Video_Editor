package com.clipforge.app.navigation

import androidx.compose.runtime.mutableStateListOf
import com.clipforge.app.data.EditType

/** Every destination in the app. */
sealed interface Screen {
    data object Onboarding : Screen
    data object Login : Screen
    data object Dashboard : Screen
    data object NewProject : Screen
    data class AiSettings(val type: EditType) : Screen
    data object Processing : Screen
    data object Editor : Screen
    data object Export : Screen
    data object Projects : Screen
    data object Reports : Screen
    data object Profile : Screen
}

/** Bottom-navigation tabs. */
enum class Tab(val screen: Screen) {
    Home(Screen.Dashboard),
    Projects(Screen.Projects),
    Reports(Screen.Reports),
    Profile(Screen.Profile),
}

/**
 * A tiny back-stack navigator, kept dependency-free so it works the same on
 * Android and iOS. Swap for a navigation library later if needed.
 */
class Navigator(start: Screen) {
    private val stack = mutableStateListOf(start)

    val current: Screen get() = stack.last()
    val canGoBack: Boolean get() = stack.size > 1

    fun push(screen: Screen) {
        stack.add(screen)
    }

    fun back() {
        if (canGoBack) stack.removeAt(stack.lastIndex)
    }

    /** Clears history, e.g. after login or logout. */
    fun reset(screen: Screen) {
        stack.clear()
        stack.add(screen)
    }

    /** Tabs keep Home at the root so Back always returns to the dashboard. */
    fun selectTab(tab: Tab) {
        stack.clear()
        stack.add(Screen.Dashboard)
        if (tab != Tab.Home) stack.add(tab.screen)
    }
}
