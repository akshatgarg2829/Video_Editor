package com.clipforge.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.clipforge.app.ui.components.LocalImageLoader
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.clipforge.app.di.AppContainer
import com.clipforge.app.domain.usecase.ExportAndPublishUseCase
import com.clipforge.app.domain.usecase.LoginUseCase
import com.clipforge.app.domain.usecase.SignUpUseCase
import com.clipforge.app.domain.usecase.StartAiEditUseCase
import com.clipforge.app.navigation.BackStackEntry
import com.clipforge.app.navigation.Navigator
import com.clipforge.app.navigation.Screen
import com.clipforge.app.navigation.Tab
import com.clipforge.app.platform.currentHourOfDay
import com.clipforge.app.presentation.aisettings.AiSettingsViewModel
import com.clipforge.app.presentation.app.AppViewModel
import com.clipforge.app.presentation.auth.LoginViewModel
import com.clipforge.app.presentation.auth.SignUpViewModel
import com.clipforge.app.presentation.dashboard.DashboardViewModel
import com.clipforge.app.presentation.editor.EditorViewModel
import com.clipforge.app.presentation.export.ExportViewModel
import com.clipforge.app.presentation.newproject.NewProjectViewModel
import com.clipforge.app.presentation.processing.ProcessingViewModel
import com.clipforge.app.presentation.profile.ProfileViewModel
import com.clipforge.app.presentation.projects.ProjectsViewModel
import com.clipforge.app.presentation.reports.ReportsViewModel
import com.clipforge.app.ui.components.LocalSnackbarHostState
import com.clipforge.app.ui.components.TabScaffold
import com.clipforge.app.ui.navigation.AnimatedNavHost
import com.clipforge.app.ui.screens.AiSettingsRoute
import com.clipforge.app.ui.screens.DashboardRoute
import com.clipforge.app.ui.screens.EditorRoute
import com.clipforge.app.ui.screens.ExportRoute
import com.clipforge.app.ui.screens.LoginRoute
import com.clipforge.app.ui.screens.SignUpRoute
import com.clipforge.app.ui.screens.NewProjectRoute
import com.clipforge.app.ui.screens.OnboardingScreen
import com.clipforge.app.ui.screens.ProcessingRoute
import com.clipforge.app.ui.screens.ProfileRoute
import com.clipforge.app.ui.screens.ProjectsRoute
import com.clipforge.app.ui.screens.ReportsRoute
import com.clipforge.app.ui.theme.CfColors
import com.clipforge.app.ui.theme.ClipforgeTheme

/** Root of the shared UI, used by both Android (MainActivity) and iOS (MainViewController). */
@Composable
fun App(container: AppContainer) {
    ClipforgeTheme {
        val appViewModel = viewModel { AppViewModel(container.authRepository) }
        val navigator = appViewModel.navigator
        val snackbar = remember { SnackbarHostState() }
        LaunchedEffect(appViewModel) {
            appViewModel.messages.collect { snackbar.showSnackbar(it) }
        }

        CompositionLocalProvider(LocalSnackbarHostState provides snackbar, LocalImageLoader provides container.imageLoader) {
            Box(Modifier.fillMaxSize()) {
                AnimatedNavHost(navigator) { entry -> Destination(entry, navigator, container) }
                SnackbarHost(
                    snackbar,
                    Modifier
                        .align(Alignment.BottomCenter)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(start = 16.dp, end = 16.dp, bottom = 92.dp),
                ) { data ->
                    Snackbar(
                        data,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = CfColors.Elevated,
                        contentColor = CfColors.TextPrimary,
                        actionColor = CfColors.PrimaryText,
                    )
                }
            }
        }
    }
}

/** Maps each [Screen] to its route; every ViewModel is scoped to its back-stack entry. */
@Composable
private fun Destination(entry: BackStackEntry, nav: Navigator, c: AppContainer) {
    val openEditor: (String) -> Unit = { nav.push(Screen.Editor(it)) }

    when (val screen = entry.screen) {
        Screen.Onboarding -> OnboardingScreen(
            onGetStarted = { nav.push(Screen.SignUp) },
            onHaveAccount = { nav.push(Screen.Login) },
        )

        Screen.Login -> LoginRoute(
            viewModel = viewModel(entry) { LoginViewModel(LoginUseCase(c.authRepository), c.authRepository) },
            onLoggedIn = { nav.reset(Screen.Dashboard) },
            // replace (not push): Login and Sign-up swap places, so Back returns to the welcome screen.
            onSignUp = { nav.replace(Screen.SignUp) },
        )

        Screen.SignUp -> SignUpRoute(
            viewModel = viewModel(entry) { SignUpViewModel(SignUpUseCase(c.authRepository)) },
            onSignedUp = { nav.reset(Screen.Dashboard) },
            onLogIn = { nav.replace(Screen.Login) },
        )

        is Screen.NewProject -> NewProjectRoute(
            viewModel = viewModel(entry) { NewProjectViewModel(c.mediaRepository, screen.preset) },
            onBack = { nav.back() },
            onContinue = { type, mediaId -> nav.push(Screen.AiSettings(type, mediaId)) },
        )

        is Screen.AiSettings -> AiSettingsRoute(
            viewModel = viewModel(entry) {
                AiSettingsViewModel(
                    type = screen.type,
                    mediaId = screen.mediaId,
                    media = c.mediaRepository,
                    startAiEdit = StartAiEditUseCase(c.projectRepository, c.editJobRepository),
                )
            },
            onBack = { nav.back() },
            // The create flow is finished: Back from Processing returns home, not to the settings.
            onStarted = { jobId -> nav.selectTab(Tab.Home); nav.push(Screen.Processing(jobId)) },
        )

        is Screen.Processing -> ProcessingRoute(
            viewModel = viewModel(entry) { ProcessingViewModel(screen.jobId, c.editJobRepository) },
            onOpenEditor = { nav.replace(Screen.Editor(it)) },
            onHome = { nav.selectTab(Tab.Home) },
        )

        is Screen.Editor -> EditorRoute(
            viewModel = viewModel(entry) { EditorViewModel(screen.projectId, c.projectRepository, c.mediaRepository) },
            onBack = { nav.back() },
            onExport = { nav.push(Screen.Export(it)) },
        )

        is Screen.Export -> ExportRoute(
            viewModel = viewModel(entry) {
                ExportViewModel(screen.projectId, c.projectRepository, ExportAndPublishUseCase(c.exportRepository))
            },
            onBack = { nav.back() },
            onHome = { nav.selectTab(Tab.Home) },
            onProjects = { nav.selectTab(Tab.Projects) },
        )

        Screen.Dashboard, Screen.Projects, Screen.Reports, Screen.Profile -> {
            val tab = Tab.of(screen) ?: Tab.Home
            val frame: @Composable (@Composable () -> Unit) -> Unit = { content ->
                TabScaffold(current = tab, onSelect = nav::selectTab, onCreate = { nav.push(Screen.NewProject()) }, content = content)
            }
            when (tab) {
                Tab.Home -> DashboardRoute(
                    viewModel = viewModel(entry) {
                        DashboardViewModel(
                            c.authRepository, c.projectRepository, c.reportRepository, c.settingsRepository, ::currentHourOfDay,
                        )
                    },
                    onNewProject = { nav.push(Screen.NewProject(it)) },
                    onOpenEditor = openEditor,
                    onOpenProjects = { nav.selectTab(Tab.Projects) },
                    onOpenReports = { nav.selectTab(Tab.Reports) },
                    onOpenProfile = { nav.selectTab(Tab.Profile) },
                    onLoggedOut = { nav.reset(Screen.Onboarding) },
                    frame = frame,
                )
                Tab.Projects -> frame {
                    ProjectsRoute(
                        viewModel = viewModel(entry) { ProjectsViewModel(c.projectRepository) },
                        onOpenEditor = openEditor,
                    )
                }
                Tab.Reports -> frame { ReportsRoute(viewModel(entry) { ReportsViewModel(c.reportRepository) }) }
                Tab.Profile -> frame {
                    ProfileRoute(
                        viewModel = viewModel(entry) { ProfileViewModel(c.authRepository, c.settingsRepository) },
                        onLoggedOut = { nav.reset(Screen.Onboarding) },
                    )
                }
            }
        }
    }
}
