package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.EditJob
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch

/**
 * The real [EditJobRepository]: the server does the editing, the app follows along.
 *
 * Starting an edit sends `POST /jobs`. Then the app asks `GET /jobs/{id}` every [pollMillis]
 * ("polling") until the job is done or failed. The polling runs in [scope], which lives as long
 * as the app, so the Dashboard keeps updating even after you leave the Processing screen.
 * Each answer also updates the project on the phone (its progress bar, and Ready at the end).
 *
 * Polling is the simplest way to follow a slow job. Later, the server could push updates
 * instead (WebSockets or push notifications).
 */
class RemoteEditJobRepository(
    private val api: JobsApi,
    private val projects: ProjectRepository,
    private val scope: CoroutineScope,
    private val pollMillis: Long = 1_000,
    /** For re-edits (a suggestion applied); null in tests that don't need it. */
    private val engine: EngineApi? = null,
) : EditJobRepository {

    /** Jobs started on this phone, as the screens see them. */
    private val jobs = mutableMapOf<String, MutableStateFlow<EditJob>>()

    override suspend fun startJob(project: Project, mediaId: String, settings: EditSettings): String {
        val dto = api.create(
            CreateJobRequestDto(
                projectId = project.id,
                mediaId = mediaId,
                aspectRatio = settings.aspectRatio.apiValue,
                targetSeconds = settings.targetLength.seconds,
                removeSilences = AiTool.RemoveSilences in settings.tools,
                captions = AiTool.Captions in settings.tools,
                brief = settings.brief.trim(),
                type = settings.type.apiValue,
                shortsCount = settings.shortsCount.takeIf { settings.makesShorts },
                shortSeconds = settings.shortSeconds.takeIf { settings.makesShorts },
                montageStyle = settings.montage.apiValue,
                montageOrder = settings.montageOrder.apiValue.takeIf { settings.makesMontage },
                removeFillers = AiTool.RemoveFillers in settings.tools,
                hypeFx = AiTool.HypeFx in settings.tools,
                music = AiTool.Music in settings.tools,
                colorGrade = AiTool.ColorGrade in settings.tools,
                cleanAudio = AiTool.CleanAudio in settings.tools,
                extraMediaIds = settings.extraMediaIds,
            ),
        )
        return track(dto, project, settings)
    }

    override suspend fun reEdit(project: Project, changes: Map<String, String>): String {
        val dto = engine?.reEdit(project.id, changes) ?: error("Re-editing needs the engine API")
        projects.getProject(project.id)?.let { projects.updateProject(it.copy(status = ProjectStatus.Editing, progressPercent = 0)) }
        return track(dto, project, EditSettings(project.type, "", project.aspectRatio, TargetLength.Auto, emptySet()))
    }

    private fun track(dto: JobDto, project: Project, settings: EditSettings): String {
        val state = MutableStateFlow(EditJob(dto.id, project.id, project.title, settings, project.sourceDurationSeconds, 0f))
        jobs[dto.id] = state
        scope.launch { follow(dto.id, state) }
        return dto.id
    }

    override suspend fun activeJobFor(project: Project): String? {
        // Started on this phone and still running: already being followed.
        jobs.values.map { it.value }.lastOrNull { it.projectId == project.id && !it.isFinished }?.let { return it.id }
        val dto = try {
            api.activeForProject(project.id)
        } catch (e: ApiException.Http) {
            if (e.status == 404) return null else throw e
        }
        follow(dto.id, project)
        return dto.id
    }

    override fun follow(jobId: String, project: Project) {
        if (jobs.containsKey(jobId)) return
        val settings = EditSettings(project.type, "", project.aspectRatio, TargetLength.Auto, emptySet())
        val state = MutableStateFlow(EditJob(jobId, project.id, project.title, settings, project.sourceDurationSeconds, 0f))
        jobs[jobId] = state
        scope.launch { follow(jobId, state) }
    }

    /** Emits each update and completes once the job is done or failed. */
    override fun observeJob(jobId: String): Flow<EditJob> {
        val state = jobs[jobId] ?: return flow { throw IllegalStateException(Strings.Errors.JOB_LOST) }
        return state.transformWhile { job ->
            emit(job)
            !job.isFinished
        }
    }

    private suspend fun follow(jobId: String, state: MutableStateFlow<EditJob>) {
        while (!state.value.isFinished) {
            delay(pollMillis)
            val dto = try {
                api.get(jobId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException.Http) {
                if (e.status == 404 || e.status == 401) {
                    state.value = state.value.copy(error = e.message ?: Strings.Errors.JOB_LOST)
                }
                continue
            } catch (e: ApiException) {
                continue // no connection for a moment: ask again next time
            }
            val job = state.value.copy(
                progress = dto.progress.coerceIn(0, 100) / 100f,
                error = when (dto.status) {
                    "failed" -> dto.error ?: Strings.Errors.JOB_FAILED
                    "cancelled" -> Strings.Processing.CANCELLED
                    else -> null
                },
            )
            state.value = job
            updateProject(job, dto)
        }
    }

    /** Mirrors the job on the project, so the Dashboard and Projects screens show it. */
    private suspend fun updateProject(job: EditJob, dto: JobDto) {
        val project = projects.getProject(job.projectId) ?: return
        val updated = when {
            job.isComplete -> project.copy(
                status = ProjectStatus.Ready,
                progressPercent = 100,
                durationSeconds = dto.outputDurationSeconds ?: project.durationSeconds,
                updatedLabel = Strings.Common.JUST_NOW,
            )
            job.isFailed -> project.copy(status = ProjectStatus.Draft, progressPercent = 0)
            else -> project.copy(status = ProjectStatus.Editing, progressPercent = (job.progress * 100).toInt())
        }
        try {
            projects.updateProject(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The server already has the right status; the list catches up on its next refresh.
        }
    }
}
