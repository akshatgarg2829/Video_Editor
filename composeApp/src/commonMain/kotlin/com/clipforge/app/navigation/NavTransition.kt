package com.clipforge.app.navigation

/** How the screen change between two back-stack entries is animated. */
enum class NavTransition {
    /** New screen slides in from the right, over the old one. */
    Push,
    /** Top screen slides out to the right, revealing the one below (also used by the back gesture). */
    Pop,
    /** Switching bottom-navigation tabs: a quick cross-fade. */
    Tab,
    /** Replacing or restarting the flow (login, logout, Processing → Editor): fade through. */
    FadeThrough,
    ;

    companion object {
        /**
         * Picks the transition from [from] to [to]. [stack] is the back stack after the change.
         * Entry ids only grow, so a smaller target id means going back.
         */
        fun between(from: BackStackEntry, to: BackStackEntry, stack: List<BackStackEntry>): NavTransition = when {
            from.id == to.id -> FadeThrough
            from.screen.isTabRoot && to.screen.isTabRoot -> Tab
            to.id < from.id -> Pop
            stack.any { it.id == from.id } -> Push
            else -> FadeThrough
        }
    }
}

private val Screen.isTabRoot: Boolean get() = com.clipforge.app.navigation.Tab.of(this) != null
