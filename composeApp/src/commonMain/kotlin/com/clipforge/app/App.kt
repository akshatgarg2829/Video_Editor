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
import com.clipforge.app.presentation.account.AccountViewModel
import com.clipforge.app.presentation.account.ForgotPasswordViewModel
import com.clipforge.app.presentation.notifications.NotificationsViewModel
import com.clipforge.app.presentation.profile.SettingsLink
import com.clipforge.app.ui.screens.AccountRoute
import com.clipforge.app.ui.screens.ForgotPasswordRoute
import com.clipforge.app.ui.screens.HelpScreen
import com.clipforge.app.ui.screens.LegalScreen
import com.clipforge.app.ui.screens.NotificationsRoute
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
        // "Share → Clipforge" from another app: open New project with the shared videos.
        LaunchedEffect(navigator) {
            com.clipforge.app.platform.IncomingShares.videos.collect { videos ->
                if (videos.isNotEmpty() && container.authRepository.currentUser.value != null) {
                    navigator.push(Screen.NewProject(shared = true))
                }
            }
        }

        // Push notifications: register this phone, and open the project when one is tapped.
        LaunchedEffect(container) { container.pushRegistration.start() }
        LaunchedEffect(navigator) {
            com.clipforge.app.platform.PushEvents.openRequests.collect { target ->
                if (target == null) return@collect
                com.clipforge.app.platform.PushEvents.take()
                if (container.authRepository.currentUser.value == null) return@collect
                navigator.push(
                    if (target.projectId != null && target.kind != "edit_failed") Screen.Editor(target.projectId) else Screen.Notifications,
                )
            }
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
            viewModel = viewModel(entry) { LoginViewModel(LoginUseCase(c.authRepository), c.authRepository, c.profileRepository) },
            onLoggedIn = { nav.reset(Screen.Dashboard) },
            // replace (not push): Login and Sign-up swap places, so Back returns to the welcome screen.
            onSignUp = { nav.replace(Screen.SignUp) },
            onForgotPassword = { nav.push(Screen.ForgotPassword(it)) },
        )

        is Screen.ForgotPassword -> ForgotPasswordRoute(
            viewModel = viewModel(entry) { ForgotPasswordViewModel(c.accountRepository, screen.email) },
            onBack = { nav.back() },
            onDone = { nav.back() },
        )

        Screen.Notifications -> NotificationsRoute(
            viewModel = viewModel(entry) { NotificationsViewModel(c.notificationRepository) },
            onBack = { nav.back() },
            onOpenProject = openEditor,
        )

        Screen.Account -> AccountRoute(
            viewModel = viewModel(entry) { AccountViewModel(c.authRepository, c.accountRepository) },
            onBack = { nav.back() },
            onAccountDeleted = { nav.reset(Screen.Onboarding) },
        )

        Screen.Help -> HelpScreen(onBack = { nav.back() })

        is Screen.Legal -> LegalScreen(privacy = screen.privacy, onBack = { nav.back() })

        Screen.SignUp -> SignUpRoute(
            viewModel = viewModel(entry) { SignUpViewModel(SignUpUseCase(c.authRepository)) },
            onSignedUp = { nav.reset(Screen.Dashboard) },
            onLogIn = { nav.replace(Screen.Login) },
        )

        is Screen.NewProject -> NewProjectRoute(
            viewModel = viewModel(entry) {
                NewProjectViewModel(
                    c.uploadQueue, screen.preset, c.mediaRepository,
                    shared = if (screen.shared) com.clipforge.app.platform.IncomingShares.take() else emptyList(),
                )
            },
            onBack = { nav.back() },
            onContinue = { type, mediaId, extras -> nav.push(Screen.AiSettings(type, mediaId, extras)) },
        )

        is Screen.AiSettings -> AiSettingsRoute(
            viewModel = viewModel(entry) {
                AiSettingsViewModel(
                    type = screen.type,
                    mediaId = screen.mediaId,
                    media = c.mediaRepository,
                    startAiEdit = StartAiEditUseCase(c.projectRepository, c.editJobRepository),
                    extraMediaIds = screen.extraMediaIds,
                    studio = c.studioRepository,
                )
            },
            onBack = { nav.back() },
            onOpenPlans = { nav.push(Screen.Plans) },
            // The create flow is finished: Back from Processing returns home, not to the settings.
            onStarted = { jobId -> nav.selectTab(Tab.Home); nav.push(Screen.Processing(jobId)) },
        )

        is Screen.Processing -> ProcessingRoute(
            viewModel = viewModel(entry) { ProcessingViewModel(screen.jobId, c.editJobRepository, c.studioRepository) },
            onOpenEditor = { nav.replace(Screen.Editor(it)) },
            onHome = { nav.selectTab(Tab.Home) },
            onWatchLive = { nav.push(Screen.Live(it)) },
        )

        is Screen.Live -> com.clipforge.app.ui.screens.LiveRoute(
            viewModel = viewModel(entry) { com.clipforge.app.presentation.live.LiveViewModel(screen.jobId, c.liveRepository) },
            onBack = { nav.back() },
        )

        is Screen.Editor -> EditorRoute(
            viewModel = viewModel(entry) { EditorViewModel(screen.projectId, c.projectRepository, c.mediaRepository, c.editJobRepository, c.exportRepository) },
            onBack = { nav.back() },
            onExport = { nav.push(Screen.Export(it)) },
            // A new version of the edit: follow it, and come back to a fresh Editor when it's done.
            onOpenProcessing = { nav.replace(Screen.Processing(it)) },
            onOpenStudio = { nav.push(Screen.Studio(it)) },
        )

        is Screen.Studio -> com.clipforge.app.ui.screens.StudioRoute(
            viewModel = viewModel(entry) {
                com.clipforge.app.presentation.studio.StudioViewModel(
                    screen.projectId, c.studioRepository, trainingEnabled = c.profileRepository.profile.value?.trainingEnabled == true,
                )
            },
            onBack = { nav.back() },
            // The hand-made version renders like any edit; the Editor opens fresh when it's done.
            onOpenProcessing = { nav.back(); nav.replace(Screen.Processing(it)) },
        )

        is Screen.Cover -> com.clipforge.app.ui.screens.CoverRoute(
            viewModel = viewModel(entry) {
                com.clipforge.app.presentation.cover.CoverViewModel(screen.projectId, c.projectRepository, c.studioRepository) { url, name ->
                    c.gallerySaver.saveImage(name, c.downloadBytes(url))
                }
            },
            onBack = { nav.back() },
        )

        Screen.Plans -> com.clipforge.app.ui.screens.PlansRoute(
            viewModel = viewModel(entry) { com.clipforge.app.presentation.account.PlansViewModel(c.profileRepository) },
            onBack = { nav.back() },
        )

        Screen.VerifyEmail -> com.clipforge.app.ui.screens.VerifyEmailRoute(
            viewModel = viewModel(entry) { com.clipforge.app.presentation.account.VerifyEmailViewModel(c.profileRepository) },
            onBack = { nav.back() },
        )

        Screen.EditingSettings -> com.clipforge.app.ui.screens.EditingSettingsRoute(
            viewModel = viewModel(entry) {
                com.clipforge.app.presentation.account.EditingSettingsViewModel(c.profileRepository, c.gallerySaver::cacheBytes, c.gallerySaver::clearCache)
            },
            onBack = { nav.back() },
            onOpenPlans = { nav.push(Screen.Plans) },
        )

        is Screen.Export -> ExportRoute(
            viewModel = viewModel(entry) {
                ExportViewModel(
                    screen.projectId, c.projectRepository, ExportAndPublishUseCase(c.exportRepository),
                    studio = c.studioRepository, defaults = c.profileRepository.profile.value?.settings,
                )
            },
            onBack = { nav.back() },
            onOpenProcessing = { nav.selectTab(Tab.Home); nav.push(Screen.Processing(it)) },
            onOpenCover = { nav.push(Screen.Cover(it)) },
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
                            c.notificationRepository, c.profileRepository,
                            com.clipforge.app.domain.usecase.OpenProjectUseCase(c.editJobRepository),
                        )
                    },
                    onOpenProcessing = { nav.push(Screen.Processing(it)) },
                    onOpenVerifyEmail = { nav.push(Screen.VerifyEmail) },
                    onOpenPlans = { nav.push(Screen.Plans) },
                    onOpenEditingSettings = { nav.push(Screen.EditingSettings) },
                    onOpenNotifications = { nav.push(Screen.Notifications) },
                    onOpenHelp = { nav.push(Screen.Help) },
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
                        viewModel = viewModel(entry) {
                            ProjectsViewModel(c.projectRepository, studio = c.studioRepository, openProject = com.clipforge.app.domain.usecase.OpenProjectUseCase(c.editJobRepository))
                        },
                        onOpenEditor = openEditor,
                        onOpenProcessing = { nav.push(Screen.Processing(it)) },
                    )
                }
                Tab.Reports -> frame { ReportsRoute(viewModel(entry) { ReportsViewModel(c.reportRepository) }) }
                Tab.Profile -> frame {
                    ProfileRoute(
                        viewModel = viewModel(entry) { ProfileViewModel(c.authRepository, c.settingsRepository, c.profileRepository) },
                        onLoggedOut = { nav.reset(Screen.Onboarding) },
                        onOpen = { link ->
                            nav.push(
                                when (link) {
                                    SettingsLink.Account -> Screen.Account
                                    SettingsLink.VerifyEmail -> Screen.VerifyEmail
                                    SettingsLink.Plans -> Screen.Plans
                                    SettingsLink.Editing -> Screen.EditingSettings
                                    SettingsLink.Help -> Screen.Help
                                    SettingsLink.Privacy -> Screen.Legal(privacy = true)
                                    SettingsLink.Terms -> Screen.Legal(privacy = false)
                                },
                            )
                        },
                    )
                }
            }
        }
    }
}
