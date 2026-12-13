package com.clipforge.app.navigation

import com.clipforge.app.domain.model.EditType
import kotlin.test.Test
import kotlin.test.assertEquals

class NavTransitionTest {

    /** Runs [change] and returns the transition from the old top to the new top. */
    private fun Navigator.transitionOf(change: Navigator.() -> Unit): NavTransition {
        val from = current
        change()
        return NavTransition.between(from, current, backStack.value)
    }

    @Test fun pushingSlidesIn() {
        val nav = Navigator(Screen.Dashboard)
        assertEquals(NavTransition.Push, nav.transitionOf { push(Screen.NewProject(EditType.Gaming)) })
        assertEquals(NavTransition.Push, nav.transitionOf { push(Screen.AiSettings(EditType.Gaming, "m1")) })
    }

    @Test fun goingBackSlidesOut() {
        val nav = Navigator(Screen.Dashboard)
        nav.push(Screen.Editor("1"))
        nav.push(Screen.Export("1"))
        assertEquals(NavTransition.Pop, nav.transitionOf { back() })
        assertEquals(NavTransition.Pop, nav.transitionOf { back() })
    }

    @Test fun backGesturePreviewIsAPop() {
        val nav = Navigator(Screen.Dashboard)
        nav.push(Screen.Editor("1"))
        val stack = nav.backStack.value
        // While the finger is down nothing has been popped yet; the preview animates top → previous.
        assertEquals(NavTransition.Pop, NavTransition.between(stack[1], stack[0], stack))
    }

    @Test fun switchingTabsCrossFades() {
        val nav = Navigator(Screen.Dashboard)
        assertEquals(NavTransition.Tab, nav.transitionOf { selectTab(Tab.Projects) })
        assertEquals(NavTransition.Tab, nav.transitionOf { selectTab(Tab.Reports) })
        assertEquals(NavTransition.Tab, nav.transitionOf { selectTab(Tab.Home) })
    }

    @Test fun restartsAndReplacementsFadeThrough() {
        val nav = Navigator(Screen.Onboarding)
        nav.push(Screen.Login)
        assertEquals(NavTransition.FadeThrough, nav.transitionOf { reset(Screen.Dashboard) })
        nav.push(Screen.Processing("job-1"))
        assertEquals(NavTransition.FadeThrough, nav.transitionOf { replace(Screen.Editor("1")) })
        assertEquals(NavTransition.FadeThrough, nav.transitionOf { reset(Screen.Onboarding) })
    }
}
