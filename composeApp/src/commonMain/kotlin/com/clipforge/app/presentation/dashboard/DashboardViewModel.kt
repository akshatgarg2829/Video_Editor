package com.clipforge.app.presentation.dashboard

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Kpi
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.NotificationRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.domain.repository.SettingsRepository
import com.clipforge.app.domain.util.greetingFor
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

/** Entries of the side drawer that opens from the avatar on the home screen. */
enum class DrawerItem(val title: String) {
    Home(Strings.Drawer.HOME),
    Projects(Strings.Drawer.PROJECTS),
    Reports(Strings.Drawer.REPORTS),
    Notifications(Strings.Drawer.NOTIFICATIONS),
    NewEdit(Strings.Drawer.NEW_EDIT),
    Profile(Strings.Drawer.PROFILE),
    ConnectedAccounts(Strings.Drawer.CONNECTED_ACCOUNTS),
    Upgrade(Strings.Drawer.UPGRADE),
    Help(Strings.Drawer.HELP),
    ;

    companion object {
        val workspace = listOf(Home, Projects, Reports, Notifications, NewEdit)
        val account = listOf(Profile, ConnectedAccounts, Help)
    }
}

data class DashboardUiState(
    val greeting: String = "",
    val user: User? = null,
    val hasUnreadNotifications: Boolean = true,
    val stats: List<Kpi> = emptyList(),
    val isLoadingStats: Boolean = true,
    val recentProjects: List<Project> = emptyList(),
    val projectCount: Int = 0,
    val isLoadingProjects: Boolean = true,
    val plan: Plan? = null,
    val isDrawerOpen: Boolean = false,
    val confirmLogout: Boolean = false,
    val isLoggingOut: Boolean = false,
    /** "Confirm your email" banner (only once the server says it isn't confirmed). */
    val showVerifyBanner: Boolean = false,
    /** First-use tips, until dismissed. */
    val showTips: Boolean = false,
    val avatarUrl: String? = null,
) {
    val userInitials: String get() = user?.initials.orEmpty()
    val planUsage: String get() = plan?.let { Strings.Drawer.planUsage(it.minutesUsed, it.minutesTotal) }.orEmpty()
    val planFraction: Float get() = plan?.let { it.minutesUsed.toFloat() / it.minutesTotal } ?: 0f
}

sealed interface DashboardEvent {
    data object CreateClicked : DashboardEvent
    data class PresetClicked(val type: EditType) : DashboardEvent
    data class ProjectClicked(val project: Project) : DashboardEvent
    data object SeeAllProjectsClicked : DashboardEvent
    data object ViewReportClicked : DashboardEvent
    data object NotificationsClicked : DashboardEvent

    // Drawer
    data object AvatarClicked : DashboardEvent
    data object DrawerDismissed : DashboardEvent
    data class DrawerItemClicked(val item: DrawerItem) : DashboardEvent
    data object LogoutClicked : DashboardEvent
    data object LogoutConfirmed : DashboardEvent
    data object LogoutDismissed : DashboardEvent
    data object VerifyEmailClicked : DashboardEvent
    data object TipsDismissed : DashboardEvent
}

sealed interface DashboardEffect {
    /** [preset] preselects the kind of video on the New project screen. */
    data class OpenNewProject(val preset: EditType?) : DashboardEffect
    data class OpenEditor(val projectId: String) : DashboardEffect
    /** A project being edited: its progress screen. */
    data class OpenProcessing(val jobId: String) : DashboardEffect
    data object OpenProjects : DashboardEffect
    data object OpenReports : DashboardEffect
    data object OpenProfile : DashboardEffect
    data object OpenNotifications : DashboardEffect
    data object OpenHelp : DashboardEffect
    data object LoggedOut : DashboardEffect
    data class ShowMessage(val message: String) : DashboardEffect
    data object OpenVerifyEmail : DashboardEffect
    data object OpenPlans : DashboardEffect
    data object OpenEditingSettings : DashboardEffect
}

class DashboardViewModel(
    private val auth: AuthRepository,
    private val projects: ProjectRepository,
    private val reports: ReportRepository,
    private val settings: SettingsRepository,
    hourOfDay: () -> Int,
    /** For the dot on the bell; null in tests that don't need it. */
    private val notifications: NotificationRepository? = null,
    /** Email confirmation, tips and plan; null in tests that don't need it. */
    private val profiles: com.clipforge.app.domain.repository.ProfileRepository? = null,
    /** A project being edited opens its progress; null (tests) opens the Editor. */
    private val openProject: com.clipforge.app.domain.usecase.OpenProjectUseCase = com.clipforge.app.domain.usecase.OpenProjectUseCase(null),
) : MviViewModel<DashboardUiState, DashboardEvent, DashboardEffect>(
    DashboardUiState(greeting = greetingFor(hourOfDay()), user = auth.currentUser.value),
) {
    init {
        viewModelScope.launch {
            projects.observeProjects().collect { list ->
                setState {
                    copy(recentProjects = list.take(RECENT_COUNT), projectCount = list.size, isLoadingProjects = false)
                }
            }
        }
        viewModelScope.launch {
            val month = reports.getReport(ReportPeriod.Month)
            // Dashboard shows the three headline numbers; the full set lives in Reports.
            setState { copy(stats = month.kpis.take(3), isLoadingStats = false) }
        }
        viewModelScope.launch {
            val plan = settings.getPlan()
            setState { copy(plan = plan) }
        }
        refreshUnread()
        profiles?.let { repo ->
            viewModelScope.launch {
                repo.profile.collect { p ->
                    if (p != null) setState { copy(showVerifyBanner = !p.emailVerified, showTips = !p.settings.onboardingDone, avatarUrl = p.avatarUrl) }
                }
            }
            viewModelScope.launch { runCatching { repo.refresh() } }
        }
    }

    /** Asks the server whether anything new happened (an edit finished while you were away). */
    fun refreshUnread() {
        val repo = notifications ?: return
        viewModelScope.launch {
            val unread = runCatching { repo.list().any { !it.read } }.getOrNull() ?: return@launch
            setState { copy(hasUnreadNotifications = unread) }
        }
    }

    override fun onEvent(event: DashboardEvent) {
        when (event) {
            DashboardEvent.CreateClicked -> sendEffect(DashboardEffect.OpenNewProject(null))
            is DashboardEvent.PresetClicked -> sendEffect(DashboardEffect.OpenNewProject(event.type))
            is DashboardEvent.ProjectClicked -> viewModelScope.launch {
                when (val to = openProject(event.project)) {
                    is com.clipforge.app.domain.usecase.ProjectDestination.Editor -> sendEffect(DashboardEffect.OpenEditor(to.projectId))
                    is com.clipforge.app.domain.usecase.ProjectDestination.Processing -> sendEffect(DashboardEffect.OpenProcessing(to.jobId))
                }
            }
            DashboardEvent.SeeAllProjectsClicked -> sendEffect(DashboardEffect.OpenProjects)
            DashboardEvent.ViewReportClicked -> sendEffect(DashboardEffect.OpenReports)
            DashboardEvent.NotificationsClicked -> openNotifications()

            DashboardEvent.AvatarClicked -> setState { copy(isDrawerOpen = true) }
            DashboardEvent.DrawerDismissed -> setState { copy(isDrawerOpen = false) }
            is DashboardEvent.DrawerItemClicked -> onDrawerItem(event.item)
            DashboardEvent.LogoutClicked -> setState { copy(isDrawerOpen = false, confirmLogout = true) }
            DashboardEvent.VerifyEmailClicked -> sendEffect(DashboardEffect.OpenVerifyEmail)
            DashboardEvent.TipsDismissed -> {
                setState { copy(showTips = false) }
                profiles?.let { repo -> viewModelScope.launch { runCatching { repo.updateSettings { it.copy(onboardingDone = true) } } } }
            }
            DashboardEvent.LogoutDismissed -> setState { copy(confirmLogout = false) }
            DashboardEvent.LogoutConfirmed -> logout()
        }
    }

    private fun onDrawerItem(item: DrawerItem) {
        setState { copy(isDrawerOpen = false) }
        when (item) {
            DrawerItem.Home -> Unit // Already here; closing the drawer is enough.
            DrawerItem.Projects -> sendEffect(DashboardEffect.OpenProjects)
            DrawerItem.Reports -> sendEffect(DashboardEffect.OpenReports)
            DrawerItem.Notifications -> openNotifications()
            DrawerItem.Help -> sendEffect(DashboardEffect.OpenHelp)
            DrawerItem.NewEdit -> sendEffect(DashboardEffect.OpenNewProject(null))
            DrawerItem.Profile -> sendEffect(DashboardEffect.OpenProfile)
            DrawerItem.ConnectedAccounts -> sendEffect(
                if (profiles != null) DashboardEffect.OpenEditingSettings else DashboardEffect.ShowMessage(Strings.Profile.linkSoon(item.title)),
            )
            DrawerItem.Upgrade -> sendEffect(if (profiles != null) DashboardEffect.OpenPlans else DashboardEffect.ShowMessage(Strings.Profile.UPGRADE_SOON))
        }
    }

    private fun openNotifications() {
        setState { copy(hasUnreadNotifications = false) }
        if (notifications != null) sendEffect(DashboardEffect.OpenNotifications)
        else sendEffect(DashboardEffect.ShowMessage(Strings.Dashboard.ALL_CAUGHT_UP))
    }

    private fun logout() {
        if (currentState.isLoggingOut) return
        setState { copy(confirmLogout = false, isLoggingOut = true) }
        viewModelScope.launch {
            auth.logout()
            setState { copy(isLoggingOut = false) }
            sendEffect(DashboardEffect.LoggedOut)
        }
    }

    companion object {
        const val RECENT_COUNT = 3
    }
}
