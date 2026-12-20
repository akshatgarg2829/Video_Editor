package com.clipforge.app.presentation.projects

import androidx.lifecycle.viewModelScope
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.StudioRepository
import com.clipforge.app.domain.usecase.FilterProjectsUseCase
import com.clipforge.app.domain.util.pluralize
import com.clipforge.app.presentation.common.MviViewModel
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class ProjectSort(val label: String) {
    Recent(Strings.Projects.SORT_RECENT),
    Oldest(Strings.Projects.SORT_OLDEST),
    Name(Strings.Projects.SORT_NAME),
    Longest(Strings.Projects.SORT_LONGEST),
}

/** The dialog open on the Projects screen, if any. */
sealed interface ProjectsDialog {
    /** Rename, copy, move to a folder or delete [project]. */
    data class Actions(val project: Project) : ProjectsDialog
    data class Rename(val project: Project, val text: String) : ProjectsDialog
    /** Move [ids] into a folder; [text] is the folder name being typed. */
    data class MoveToFolder(val ids: Set<String>, val text: String) : ProjectsDialog
    data class ConfirmDelete(val ids: Set<String>) : ProjectsDialog
}

data class ProjectsUiState(
    val all: List<Project> = emptyList(),
    val visible: List<Project> = emptyList(),
    val query: String = "",
    /** null = "All". */
    val filter: EditType? = null,
    /** null = every folder. */
    val folder: String? = null,
    val sort: ProjectSort = ProjectSort.Recent,
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    /** The last refresh couldn't reach the server: the list may be out of date. */
    val offline: Boolean = false,
    /** Projects ticked in selection mode; null when not selecting. */
    val selection: Set<String>? = null,
    val dialog: ProjectsDialog? = null,
    val isWorking: Boolean = false,
) {
    val countLabel: String get() = pluralize(visible.size, Strings.Units.VIDEO)
    val isEmpty: Boolean get() = !isLoading && visible.isEmpty()
    val folders: List<String> get() = all.mapNotNull { it.folder }.distinct().sorted()
    val isSelecting: Boolean get() = selection != null
    val emptyMessage: String
        get() = if (all.isEmpty()) Strings.Projects.EMPTY
        else Strings.Projects.NO_MATCH
}

sealed interface ProjectsEvent {
    data class QueryChanged(val value: String) : ProjectsEvent
    data class FilterSelected(val type: EditType?) : ProjectsEvent
    data class FolderSelected(val folder: String?) : ProjectsEvent
    data class SortSelected(val sort: ProjectSort) : ProjectsEvent
    data class ProjectClicked(val project: Project) : ProjectsEvent
    data object Refresh : ProjectsEvent
    data class MoreClicked(val project: Project) : ProjectsEvent
    /** Start selecting, with [project] ticked. */
    data class StartSelecting(val project: Project) : ProjectsEvent
    data object SelectAll : ProjectsEvent
    data object StopSelecting : ProjectsEvent
    data class RenameClicked(val project: Project) : ProjectsEvent
    data class DuplicateClicked(val project: Project) : ProjectsEvent
    /** Move [project], or the selection when null. */
    data class MoveClicked(val project: Project?) : ProjectsEvent
    /** Delete [project], or the selection when null. */
    data class DeleteClicked(val project: Project?) : ProjectsEvent
    data class DialogTextChanged(val text: String) : ProjectsEvent
    data object DialogConfirmed : ProjectsEvent
    data object DialogDismissed : ProjectsEvent
}

sealed interface ProjectsEffect {
    data class OpenEditor(val projectId: String) : ProjectsEffect
    /** A project being edited: its progress screen. */
    data class OpenProcessing(val jobId: String) : ProjectsEffect
    data class ShowMessage(val message: String) : ProjectsEffect
}

class ProjectsViewModel(
    projects: ProjectRepository,
    private val filterProjects: FilterProjectsUseCase = FilterProjectsUseCase(),
    /** Refresh, copy, folders, rename and delete several; null (tests) turns those off. */
    private val studio: StudioRepository? = null,
    /** A project being edited opens its progress; null (tests) opens the Editor. */
    private val openProject: com.clipforge.app.domain.usecase.OpenProjectUseCase = com.clipforge.app.domain.usecase.OpenProjectUseCase(null),
) : MviViewModel<ProjectsUiState, ProjectsEvent, ProjectsEffect>(ProjectsUiState()) {

    init {
        viewModelScope.launch {
            projects.observeProjects().collect { list ->
                setState {
                    val ids = list.map { it.id }.toSet()
                    copy(all = list, isLoading = false, selection = selection?.intersect(ids)).filtered()
                }
            }
        }
    }

    override fun onEvent(event: ProjectsEvent) {
        when (event) {
            is ProjectsEvent.QueryChanged -> setState { copy(query = event.value).filtered() }
            is ProjectsEvent.FilterSelected -> setState { copy(filter = event.type).filtered() }
            is ProjectsEvent.FolderSelected -> setState { copy(folder = event.folder).filtered() }
            is ProjectsEvent.SortSelected -> setState { copy(sort = event.sort).filtered() }
            is ProjectsEvent.ProjectClicked -> {
                val selection = currentState.selection
                if (selection != null) {
                    val id = event.project.id
                    setState { copy(selection = if (id in selection) selection - id else selection + id) }
                } else {
                    viewModelScope.launch {
                        when (val to = openProject(event.project)) {
                            is com.clipforge.app.domain.usecase.ProjectDestination.Editor -> sendEffect(ProjectsEffect.OpenEditor(to.projectId))
                            is com.clipforge.app.domain.usecase.ProjectDestination.Processing -> sendEffect(ProjectsEffect.OpenProcessing(to.jobId))
                        }
                    }
                }
            }
            ProjectsEvent.Refresh -> refresh()
            is ProjectsEvent.MoreClicked -> setState { copy(dialog = ProjectsDialog.Actions(event.project)) }
            is ProjectsEvent.StartSelecting -> setState { copy(selection = setOf(event.project.id), dialog = null) }
            ProjectsEvent.SelectAll -> setState { copy(selection = visible.map { it.id }.toSet()) }
            ProjectsEvent.StopSelecting -> setState { copy(selection = null) }
            is ProjectsEvent.RenameClicked -> setState { copy(dialog = ProjectsDialog.Rename(event.project, event.project.title)) }
            is ProjectsEvent.DuplicateClicked -> duplicate(event.project)
            is ProjectsEvent.MoveClicked -> {
                val ids = event.project?.let { setOf(it.id) } ?: currentState.selection.orEmpty()
                if (ids.isNotEmpty()) setState { copy(dialog = ProjectsDialog.MoveToFolder(ids, event.project?.folder.orEmpty())) }
            }
            is ProjectsEvent.DeleteClicked -> {
                val ids = event.project?.let { setOf(it.id) } ?: currentState.selection.orEmpty()
                if (ids.isNotEmpty()) setState { copy(dialog = ProjectsDialog.ConfirmDelete(ids)) }
            }
            is ProjectsEvent.DialogTextChanged -> setState {
                copy(
                    dialog = when (val d = dialog) {
                        is ProjectsDialog.Rename -> d.copy(text = event.text.take(120))
                        is ProjectsDialog.MoveToFolder -> d.copy(text = event.text.take(60))
                        else -> d
                    },
                )
            }
            ProjectsEvent.DialogConfirmed -> confirm()
            ProjectsEvent.DialogDismissed -> setState { copy(dialog = null) }
        }
    }

    private fun ProjectsUiState.filtered(): ProjectsUiState {
        val matching = filterProjects(all, filter, query).filter { folder == null || it.folder == folder }
        val sorted = when (sort) {
            ProjectSort.Recent -> matching.sortedByDescending { it.updatedAtMillis }
            ProjectSort.Oldest -> matching.sortedBy { it.updatedAtMillis }
            ProjectSort.Name -> matching.sortedBy { it.title.lowercase() }
            ProjectSort.Longest -> matching.sortedByDescending { it.durationSeconds }
        }
        // Keep the server's order when times are unknown (sample data).
        return copy(visible = if (sort == ProjectSort.Recent && all.all { it.updatedAtMillis == 0L }) matching else sorted)
    }

    private fun refresh() {
        val repo = studio ?: return
        setState { copy(isRefreshing = true) }
        viewModelScope.launch {
            try {
                repo.refreshProjects()
                setState { copy(isRefreshing = false, offline = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setState { copy(isRefreshing = false, offline = true) }
            }
        }
    }

    private fun duplicate(project: Project) {
        val repo = studio ?: return
        setState { copy(dialog = null, isWorking = true) }
        work {
            repo.duplicate(project.id)
            sendEffect(ProjectsEffect.ShowMessage(Strings.Projects.DUPLICATED))
        }
    }

    private fun confirm() {
        val repo = studio ?: return
        when (val d = currentState.dialog) {
            is ProjectsDialog.Rename -> {
                val title = d.text.trim()
                if (title.isEmpty()) return
                setState { copy(dialog = null) }
                work { repo.updateDetails(d.project.id, title = title) }
            }
            is ProjectsDialog.MoveToFolder -> {
                setState { copy(dialog = null) }
                work {
                    d.ids.forEach { repo.updateDetails(it, folder = d.text.trim()) }
                    setState { copy(selection = null) }
                    sendEffect(ProjectsEffect.ShowMessage(if (d.text.isBlank()) Strings.Projects.REMOVED_FROM_FOLDER else Strings.Projects.movedTo(d.text.trim())))
                }
            }
            is ProjectsDialog.ConfirmDelete -> {
                setState { copy(dialog = null) }
                work {
                    val n = repo.deleteMany(d.ids.toList())
                    setState { copy(selection = null) }
                    sendEffect(ProjectsEffect.ShowMessage(Strings.Projects.deleted(n)))
                }
            }
            else -> setState { copy(dialog = null) }
        }
    }

    private fun work(block: suspend () -> Unit) {
        setState { copy(isWorking = true) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                sendEffect(ProjectsEffect.ShowMessage(e.message ?: Strings.Errors.REQUEST_FAILED))
            } finally {
                setState { copy(isWorking = false) }
            }
        }
    }
}
