package com.clipforge.server.jobs

import com.clipforge.server.media.MediaRepository
import com.clipforge.server.media.MediaStatus
import com.clipforge.server.projects.ProjectRepository
import com.clipforge.server.projects.ProjectStatus
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

sealed interface CreateJobResult {
    data class Success(val job: JobDto) : CreateJobResult
    data class InvalidInput(val fieldErrors: Map<String, String>) : CreateJobResult
    data object ProjectNotFound : CreateJobResult
    data object MediaNotFound : CreateJobResult
    /** The video hasn't finished uploading. */
    data object MediaNotReady : CreateJobResult
}

/**
 * The rules for starting and reading AI edits. Starting one only *queues* it: the slow work
 * happens later in [JobWorker], so the app gets its answer at once.
 */
class JobService(
    private val jobs: JobRepository,
    private val projects: ProjectRepository,
    private val media: MediaRepository,
    private val clock: Clock,
    /** Called after a job is queued, so the worker starts straight away instead of at its next check. */
    private val onQueued: () -> Unit = {},
) {
    suspend fun create(userId: String, request: CreateJobRequest): CreateJobResult {
        val errors = buildMap {
            if (request.brief.length > MAX_BRIEF_LENGTH) put("brief", "Keep the request under $MAX_BRIEF_LENGTH characters.")
            request.targetSeconds?.let { if (it !in 5..MAX_SECONDS) put("targetSeconds", "The target length must be between 5 seconds and 12 hours.") }
        }
        if (errors.isNotEmpty()) return CreateJobResult.InvalidInput(errors)

        // Both must belong to this user: someone else's ids look exactly like "not found".
        val project = projects.find(userId, request.projectId) ?: return CreateJobResult.ProjectNotFound
        val footage = media.find(userId, request.mediaId) ?: return CreateJobResult.MediaNotFound
        if (footage.status != MediaStatus.Ready) return CreateJobResult.MediaNotReady

        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val job = jobs.create(
            EditJob(
                id = "job_" + UUID.randomUUID().toString().replace("-", ""),
                userId = userId,
                projectId = project.id,
                mediaId = footage.id,
                aspectRatio = request.aspectRatio,
                targetSeconds = request.targetSeconds,
                removeSilences = request.removeSilences,
                captions = request.captions,
                brief = request.brief.trim(),
                status = JobStatus.Queued,
                stage = JobStage.Queued,
                progress = 0,
                error = null,
                outputMediaId = null,
                createdAt = now,
                updatedAt = now,
            ),
        )
        projects.update(project.copy(status = ProjectStatus.Editing, updatedAt = now))
        onQueued()
        return CreateJobResult.Success(job.toDto())
    }

    suspend fun get(userId: String, id: String): JobDto? {
        val job = jobs.find(userId, id) ?: return null
        val output = job.outputMediaId?.let { media.find(userId, it) }
        return job.toDto(outputDurationSeconds = output?.durationSeconds)
    }

    companion object {
        const val MAX_BRIEF_LENGTH = 2000
        const val MAX_SECONDS = 43_200
    }
}
