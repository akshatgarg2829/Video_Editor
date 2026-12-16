package com.clipforge.server.jobs

import com.clipforge.server.engine.CaptionStyle
import com.clipforge.server.engine.EditSummary
import com.clipforge.server.engine.OutputQuality
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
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
                type = request.type ?: project.type,
                options = JobOptions(
                    removeFillers = request.removeFillers,
                    captionStyle = request.captionStyle,
                    hypeFx = request.hypeFx,
                    music = request.music,
                    colorGrade = request.colorGrade,
                    cleanAudio = request.cleanAudio,
                ),
            ),
        )
        projects.update(project.copy(status = ProjectStatus.Editing, aspectRatio = request.aspectRatio, updatedAt = now))
        onQueued()
        return CreateJobResult.Success(job.toDto())
    }

    /**
     * Runs the project's last edit again with [changes] applied (from a suggestion the user tapped
     * in the Editor, e.g. `music=true`). The footage's analysis is reused, so it's quick.
     */
    suspend fun reEdit(userId: String, projectId: String, changes: Map<String, String>): CreateJobResult {
        val last = jobs.latestDone(userId, projectId) ?: return CreateJobResult.ProjectNotFound
        val o = last.options
        fun bool(key: String, current: Boolean) = changes[key]?.toBooleanStrictOrNull() ?: current
        val request = CreateJobRequest(
            projectId = projectId,
            mediaId = last.mediaId,
            aspectRatio = changes["aspectRatio"]?.let { v -> AspectRatio.entries.firstOrNull { it.dbValue == v } } ?: last.aspectRatio,
            targetSeconds = changes["target"]?.toIntOrNull() ?: last.targetSeconds,
            removeSilences = bool("removeSilences", last.removeSilences),
            captions = bool("captions", last.captions) || changes.containsKey("captionStyle"),
            brief = last.brief,
            type = changes["type"]?.let { v -> ProjectType.entries.firstOrNull { it.dbValue == v } } ?: last.type,
            removeFillers = bool("removeFillers", o.removeFillers),
            captionStyle = changes["captionStyle"]?.let { CaptionStyle.fromDb(it) } ?: o.captionStyle,
            hypeFx = bool("hypeFx", o.hypeFx),
            music = bool("music", o.music),
            colorGrade = bool("colorGrade", o.colorGrade),
            cleanAudio = bool("cleanAudio", o.cleanAudio),
        )
        return create(userId, request)
    }

    /**
     * Renders the project's finished edit again at another size or frame rate. The same plan comes
     * out (the engine is deterministic and reuses the analysis), only sharper or smoother.
     */
    suspend fun export(userId: String, projectId: String, quality: OutputQuality, fps: Int): CreateJobResult {
        val last = jobs.latestDone(userId, projectId) ?: return CreateJobResult.ProjectNotFound
        if (fps != 30 && fps != 60) return CreateJobResult.InvalidInput(mapOf("fps" to "Pick 30 or 60 frames per second."))
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val job = jobs.create(
            last.copy(
                id = "job_" + UUID.randomUUID().toString().replace("-", ""),
                status = JobStatus.Queued,
                stage = JobStage.Queued,
                progress = 0,
                error = null,
                outputMediaId = null,
                createdAt = now,
                updatedAt = now,
                kind = JobKind.Export,
                options = last.options.copy(quality = quality, fps = fps),
                summary = null,
            ),
        )
        onQueued()
        return CreateJobResult.Success(job.toDto())
    }

    /** The suggestions and summary of a project's latest finished edit. */
    suspend fun latestSummary(userId: String, projectId: String): EditSummary? = jobs.latestDone(userId, projectId)?.summary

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
