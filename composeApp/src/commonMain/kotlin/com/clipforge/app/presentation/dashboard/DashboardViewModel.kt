package com.clipforge.app.presentation.dashboard

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Kpi
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.domain.util.greetingFor
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.launch

data class DashboardUiState(
    val greeting: String = "",
    val userInitials: String = "",
    val hasUnreadNotifications: Boolean = true,
    val stats: List<Kpi> = emptyList(),
    val isLoadingStats: Boolean = true,
    val recentProjects: List<Project> = emptyList(),
    val isLoadingProjects: Boolean = true,
)

sealed interface DashboardEvent {
    data object CreateClicked : DashboardEvent
    data class PresetClicked(val type: EditType) : DashboardEvent
    data class ProjectClicked(val project: Project) : DashboardEvent
    data object SeeAllProjectsClicked : DashboardEvent
    data object ViewReportClicked : DashboardEvent
    data object NotificationsClicked : DashboardEvent
}

sealed interface DashboardEffect {
    /** [preset] preselects the kind of video on the New project screen. */
    data class OpenNewProject(val preset: EditType?) : DashboardEffect
    data class OpenEditor(val projectId: String) : DashboardEffect
    data object OpenProjects : DashboardEffect
    data object OpenReports : DashboardEffect
    data class ShowMessage(val message: String) : DashboardEffect
}

class DashboardViewModel(
    auth: AuthRepository,
    private val projects: ProjectRepository,
    private val reports: ReportRepository,
    hourOfDay: () -> Int,
) : MviViewModel<DashboardUiState, DashboardEvent, DashboardEffect>(
    DashboardUiState(
        greeting = greetingFor(hourOfDay()),
        userInitials = auth.currentUser.value?.initials.orEmpty(),
    ),
) {
    init {
        viewModelScope.launch {
            projects.observeProjects().collect { list ->
                setState { copy(recentProjects = list.take(RECENT_COUNT), isLoadingProjects = false) }
            }
        }
        viewModelScope.launch {
            val month = reports.getReport(ReportPeriod.Month)
            // Dashboard shows the three headline numbers; the full set lives in Reports.
            setState { copy(stats = month.kpis.take(3), isLoadingStats = false) }
        }
    }

    override fun onEvent(event: DashboardEvent) {
        when (event) {
            DashboardEvent.CreateClicked -> sendEffect(DashboardEffect.OpenNewProject(null))
            is DashboardEvent.PresetClicked -> sendEffect(DashboardEffect.OpenNewProject(event.type))
            is DashboardEvent.ProjectClicked -> sendEffect(DashboardEffect.OpenEditor(event.project.id))
            DashboardEvent.SeeAllProjectsClicked -> sendEffect(DashboardEffect.OpenProjects)
            DashboardEvent.ViewReportClicked -> sendEffect(DashboardEffect.OpenReports)
            DashboardEvent.NotificationsClicked -> {
                setState { copy(hasUnreadNotifications = false) }
                sendEffect(DashboardEffect.ShowMessage(Strings.Dashboard.ALL_CAUGHT_UP))
            }
        }
    }

    companion object {
        const val RECENT_COUNT = 3
    }
}
