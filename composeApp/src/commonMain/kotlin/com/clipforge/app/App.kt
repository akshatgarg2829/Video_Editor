package com.clipforge.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.clipforge.app.navigation.Navigator
import com.clipforge.app.navigation.Screen
import com.clipforge.app.navigation.Tab
import com.clipforge.app.theme.CfColors
import com.clipforge.app.theme.ClipforgeTheme
import com.clipforge.app.ui.components.TabScaffold
import com.clipforge.app.ui.screens.AiSettingsScreen
import com.clipforge.app.ui.screens.DashboardScreen
import com.clipforge.app.ui.screens.EditorScreen
import com.clipforge.app.ui.screens.ExportScreen
import com.clipforge.app.ui.screens.LoginScreen
import com.clipforge.app.ui.screens.NewProjectScreen
import com.clipforge.app.ui.screens.OnboardingScreen
import com.clipforge.app.ui.screens.ProcessingScreen
import com.clipforge.app.ui.screens.ProfileScreen
import com.clipforge.app.ui.screens.ProjectsScreen
import com.clipforge.app.ui.screens.ReportsScreen

@Composable
fun App(navigator: Navigator = remember { Navigator(Screen.Onboarding) }) {
    ClipforgeTheme {
        Box(Modifier.fillMaxSize().background(CfColors.Background)) {
            when (val screen = navigator.current) {
                Screen.Onboarding -> OnboardingScreen(
                    onGetStarted = { navigator.push(Screen.Login) },
                    onHaveAccount = { navigator.push(Screen.Login) },
                )
                Screen.Login -> LoginScreen(onLoggedIn = { navigator.reset(Screen.Dashboard) })
                Screen.NewProject -> NewProjectScreen(
                    onBack = navigator::back,
                    onContinue = { type -> navigator.push(Screen.AiSettings(type)) },
                )
                is Screen.AiSettings -> AiSettingsScreen(
                    type = screen.type,
                    onBack = navigator::back,
                    onGenerate = { navigator.push(Screen.Processing) },
                )
                Screen.Processing -> ProcessingScreen(
                    onClose = { navigator.reset(Screen.Dashboard) },
                    onPreview = { navigator.reset(Screen.Dashboard); navigator.push(Screen.Editor) },
                )
                Screen.Editor -> EditorScreen(onBack = navigator::back, onExport = { navigator.push(Screen.Export) })
                Screen.Export -> ExportScreen(
                    onBack = navigator::back,
                    onHome = { navigator.reset(Screen.Dashboard) },
                    onProjects = { navigator.selectTab(Tab.Projects) },
                )
                Screen.Dashboard, Screen.Projects, Screen.Reports, Screen.Profile -> {
                    val tab = Tab.entries.first { it.screen == screen }
                    TabScaffold(
                        current = tab,
                        onSelect = navigator::selectTab,
                        onCreate = { navigator.push(Screen.NewProject) },
                    ) {
                        when (tab) {
                            Tab.Home -> DashboardScreen(
                                onCreate = { navigator.push(Screen.NewProject) },
                                onOpenProject = { navigator.push(Screen.Editor) },
                                onSeeAllProjects = { navigator.selectTab(Tab.Projects) },
                                onViewReport = { navigator.selectTab(Tab.Reports) },
                            )
                            Tab.Projects -> ProjectsScreen(onOpenProject = { navigator.push(Screen.Editor) })
                            Tab.Reports -> ReportsScreen()
                            Tab.Profile -> ProfileScreen(onLogout = { navigator.reset(Screen.Onboarding) })
                        }
                    }
                }
            }
        }
    }
}
