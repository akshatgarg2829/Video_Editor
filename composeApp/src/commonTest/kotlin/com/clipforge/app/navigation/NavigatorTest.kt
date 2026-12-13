package com.clipforge.app.navigation

import com.clipforge.app.domain.model.EditType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class NavigatorTest {
    private fun Navigator.screens() = backStack.value.map { it.screen }

    @Test fun startsAtGivenScreen() {
        val nav = Navigator(Screen.Onboarding)
        assertEquals(Screen.Onboarding, nav.current.screen)
        assertFalse(nav.canGoBack)
    }

    @Test fun pushAndBack() {
        val nav = Navigator(Screen.Dashboard)
        nav.push(Screen.NewProject())
        nav.push(Screen.AiSettings(EditType.Gaming, "m1"))
        assertEquals(Screen.AiSettings(EditType.Gaming, "m1"), nav.current.screen)
        assertTrue(nav.back())
        assertEquals(Screen.NewProject(), nav.current.screen)
    }

    @Test fun backAtRootDoesNothing() {
        val nav = Navigator(Screen.Dashboard)
        assertFalse(nav.back())
        assertEquals(listOf(Screen.Dashboard), nav.screens())
    }

    @Test fun resetClearsHistory() {
        val nav = Navigator(Screen.Onboarding)
        nav.push(Screen.Login)
        nav.reset(Screen.Dashboard)
        assertEquals(listOf(Screen.Dashboard), nav.screens())
    }

    @Test fun tabsSitOnTopOfHome() {
        val nav = Navigator(Screen.Dashboard)
        nav.push(Screen.Editor("1"))
        nav.selectTab(Tab.Reports)
        assertEquals(listOf(Screen.Dashboard, Screen.Reports), nav.screens())
        nav.selectTab(Tab.Profile)
        assertEquals(listOf(Screen.Dashboard, Screen.Profile), nav.screens())
        nav.selectTab(Tab.Home)
        assertEquals(listOf(Screen.Dashboard), nav.screens())
    }

    @Test fun selectingTabsReusesTheDashboardEntry() {
        val nav = Navigator(Screen.Dashboard)
        val home = nav.current
        nav.selectTab(Tab.Projects)
        nav.selectTab(Tab.Home)
        assertSame(home, nav.current)
    }

    @Test fun replaceSwapsCurrentScreen() {
        val nav = Navigator(Screen.Dashboard)
        nav.push(Screen.Processing("job-1"))
        nav.replace(Screen.Editor("1"))
        assertEquals(listOf(Screen.Dashboard, Screen.Editor("1")), nav.screens())
    }

    @Test fun everyEntryHasItsOwnId() {
        val nav = Navigator(Screen.Dashboard)
        nav.push(Screen.Editor("1"))
        nav.push(Screen.Editor("1"))
        val ids = nav.backStack.value.map { it.id }
        assertEquals(ids.distinct(), ids)
    }

    @Test fun tabLookup() {
        assertEquals(Tab.Reports, Tab.of(Screen.Reports))
        assertEquals(null, Tab.of(Screen.Login))
    }
}
