package com.clipforge.app.presentation.projects

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.usecase.FilterProjectsUseCase
import com.clipforge.app.domain.util.pluralize
import com.clipforge.app.presentation.common.MviViewModel
import kotlinx.coroutines.launch

data class ProjectsUiState(
    val all: List<Project> = emptyList(),
    val visible: List<Project> = emptyList(),
    val query: String = "",
    /** null = "All". */
    val filter: EditType? = null,
    val isLoading: Boolean = true,
) {
    val countLabel: String get() = pluralize(visible.size, "video")
    val isEmpty: Boolean get() = !isLoading && visible.isEmpty()
    val emptyMessage: String
        get() = if (all.isEmpty()) "No projects yet. Tap + to start your first AI edit."
        else "No projects match. Try another search or filter."
}

sealed interface ProjectsEvent {
    data class QueryChanged(val value: String) : ProjectsEvent
    data class FilterSelected(val type: EditType?) : ProjectsEvent
    data class ProjectClicked(val project: Project) : ProjectsEvent
}

sealed interface ProjectsEffect {
    data class OpenEditor(val projectId: String) : ProjectsEffect
}

class ProjectsViewModel(
    projects: ProjectRepository,
    private val filterProjects: FilterProjectsUseCase = FilterProjectsUseCase(),
) : MviViewModel<ProjectsUiState, ProjectsEvent, ProjectsEffect>(ProjectsUiState()) {

    init {
        viewModelScope.launch {
            projects.observeProjects().collect { list ->
                setState { copy(all = list, isLoading = false).filtered() }
            }
        }
    }

    override fun onEvent(event: ProjectsEvent) {
        when (event) {
            is ProjectsEvent.QueryChanged -> setState { copy(query = event.value).filtered() }
            is ProjectsEvent.FilterSelected -> setState { copy(filter = event.type).filtered() }
            is ProjectsEvent.ProjectClicked -> sendEffect(ProjectsEffect.OpenEditor(event.project.id))
        }
    }

    private fun ProjectsUiState.filtered() = copy(visible = filterProjects(all, filter, query))
}
