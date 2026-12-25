package com.clipforge.server.jobs

import com.clipforge.server.account.UsageMeter
import com.clipforge.server.account.UserSettings
import com.clipforge.server.engine.EditTimeline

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
    /** This month's AI minutes are used up. */
    data class QuotaExceeded(val minutesLeft: Int) : CreateJobResult
    /** That export quality needs Pro. */
    data object PlanRequired : CreateJobResult

    /** This user already has [MAX_ACTIVE_JOBS_PER_USER] edits waiting or running. */
    data object TooManyJobs : CreateJobResult
}

/**
 * Edits waiting or running per user. The server edits one video at a time, so without a limit one
 * account could queue hundreds of re-edits (re-editing the same footage costs no AI minutes) and
 * everyone else would wait behind them.
 */
const val MAX_ACTIVE_JOBS_PER_USER = 3

/** Reply to `GET /api/v1/jobs/estimate`: what an edit will cost and roughly how long it takes. */
@kotlinx.serialization.Serializable
data class EstimateDto(
    val footageSeconds: Int,
    /** AI minutes it uses from the plan (0 for footage already edited this month). */
    val minutes: Int,
    val minutesLeft: Int,
    val fits: Boolean,
    /** Rough processing time on this server. */
    val estimatedSeconds: Int,
)

/** The edit version the project shows: the one the user picked, else the newest finished edit. */
suspend fun JobRepository.currentEdit(projects: ProjectRepository, userId: String, projectId: String): EditJob? {
    val chosen = projects.find(userId, projectId)?.currentJobId?.let { find(userId, it) }
    return chosen?.takeIf { it.status == JobStatus.Done && it.kind == JobKind.Edit } ?: latestDone(userId, projectId)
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
    /** Plan limits; null (tests) means no limits. */
    private val usage: UsageMeter? = null,
    /** The user's settings (default caption language); null in tests. */
    private val settings: (suspend (String) -> UserSettings?) = { null },
    /** Stops a job the worker is running right now; true if it was. */
    private val stopRunning: (String) -> Boolean = { false },
    /** Told about each hand-made edit (its caption fixes become training data). */
    private val onManualEdit: suspend (userId: String, base: EditJob, timeline: EditTimeline) -> Unit = { _, _, _ -> },
) {
    suspend fun create(userId: String, request: CreateJobRequest): CreateJobResult {
        val errors = buildMap {
            if (request.brief.length > MAX_BRIEF_LENGTH) put("brief", "Keep the request under $MAX_BRIEF_LENGTH characters.")
            request.targetSeconds?.let { if (it !in 5..MAX_SECONDS) put("targetSeconds", "The target length must be between 5 seconds and 12 hours.") }
            request.shortsCount?.let { if (it !in 1..com.clipforge.server.engine.CommandReader.MAX_SHORTS) put("shortsCount", "Make between 1 and ${com.clipforge.server.engine.CommandReader.MAX_SHORTS} clips.") }
            request.shortSeconds?.let { if (it !in 3..180) put("shortSeconds", "Each clip must be between 3 seconds and 3 minutes.") }
            request.montageStyle?.let { if (com.clipforge.server.engine.MontageStyle.fromId(it) == null) put("montageStyle", "Pick kills, funny, hype or mix.") }
            request.montageOrder?.let { if (com.clipforge.server.engine.MontageOrder.fromId(it) == null) put("montageOrder", "Pick buildup, best_first or story.") }
        }
        if (errors.isNotEmpty()) return CreateJobResult.InvalidInput(errors)

        if (request.extraMediaIds.size > MAX_EXTRA_CLIPS) return CreateJobResult.InvalidInput(mapOf("extraMediaIds" to "Join at most ${MAX_EXTRA_CLIPS + 1} clips in one project."))

        // Both must belong to this user: someone else's ids look exactly like "not found".
        val project = projects.find(userId, request.projectId) ?: return CreateJobResult.ProjectNotFound
        val footage = media.find(userId, request.mediaId) ?: return CreateJobResult.MediaNotFound
        if (footage.status != MediaStatus.Ready) return CreateJobResult.MediaNotReady
        var totalSeconds = footage.durationSeconds
        for (id in request.extraMediaIds) {
            val more = media.find(userId, id) ?: return CreateJobResult.MediaNotFound
            if (more.status != MediaStatus.Ready) return CreateJobResult.MediaNotReady
            totalSeconds += more.durationSeconds
        }
        if (usage != null && !usage.allows(userId, footage.id, totalSeconds)) {
            return CreateJobResult.QuotaExceeded((usage.plan(userId).monthlyMinutes - usage.minutesUsed(userId)).coerceAtLeast(0))
        }
        val language = request.language?.lowercase()?.takeIf { it == "auto" || Regex("[a-z]{2}").matches(it) }
            ?: settings(userId)?.captionLanguage ?: "auto"

        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        if (jobs.activeCount(userId) >= MAX_ACTIVE_JOBS_PER_USER) return CreateJobResult.TooManyJobs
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
                    extraMediaIds = request.extraMediaIds,
                    language = language,
                    shortsCount = request.shortsCount?.takeIf { it >= 2 },
                    shortSeconds = request.shortSeconds,
                    montageStyle = request.montageStyle,
                    montageOrder = request.montageOrder,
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
        val last = jobs.currentEdit(projects, userId, projectId) ?: return CreateJobResult.ProjectNotFound
        val o = last.options
        fun bool(key: String, current: Boolean) = changes[key]?.toBooleanStrictOrNull() ?: current
        val request = CreateJobRequest(
            projectId = projectId,
            mediaId = last.mediaId,
            aspectRatio = changes["aspectRatio"]?.let { v -> AspectRatio.entries.firstOrNull { it.dbValue == v } } ?: last.aspectRatio,
            targetSeconds = changes["target"]?.toIntOrNull() ?: last.targetSeconds,
            removeSilences = bool("removeSilences", last.removeSilences),
            captions = bool("captions", last.captions) || changes.containsKey("captionStyle"),
            // A new description ("remove the parts with a car", from tapping "car" in the app).
            brief = changes["brief"]?.trim()?.take(MAX_BRIEF_LENGTH) ?: last.brief,
            type = changes["type"]?.let { v -> ProjectType.entries.firstOrNull { it.dbValue == v } } ?: last.type,
            removeFillers = bool("removeFillers", o.removeFillers),
            captionStyle = changes["captionStyle"]?.let { CaptionStyle.fromDb(it) } ?: o.captionStyle,
            hypeFx = bool("hypeFx", o.hypeFx),
            music = bool("music", o.music),
            colorGrade = bool("colorGrade", o.colorGrade),
            cleanAudio = bool("cleanAudio", o.cleanAudio),
            extraMediaIds = o.extraMediaIds,
            language = o.language,
            shortsCount = changes["shorts"]?.toIntOrNull() ?: o.shortsCount,
            shortSeconds = changes["shortSeconds"]?.toIntOrNull() ?: o.shortSeconds,
            montageStyle = changes["montageStyle"] ?: o.montageStyle,
            montageOrder = changes["montageOrder"] ?: o.montageOrder,
        )
        return create(userId, request)
    }

    /**
     * Renders an edit the user made by hand in the Editor: their clips, speeds, captions, text and
     * music, with the look of the version they started from. The analysis is reused, so it's quick.
     */
    suspend fun manual(userId: String, projectId: String, timeline: EditTimeline): CreateJobResult {
        val base = jobs.currentEdit(projects, userId, projectId) ?: return CreateJobResult.ProjectNotFound
        // The engine's measured length is exact; the upload's length is what the phone reported.
        val reported = (listOf(base.mediaId) + base.options.extraMediaIds).sumOf { media.find(userId, it)?.durationSeconds ?: 0 }.toDouble()
        val sourceSeconds = base.summary?.sourceSeconds?.takeIf { it > 0 } ?: reported
        val problems = timeline.problems(sourceSeconds)
        if (problems.isNotEmpty()) return CreateJobResult.InvalidInput(mapOf("timeline" to problems.first()))
        val project = projects.find(userId, projectId) ?: return CreateJobResult.ProjectNotFound
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        if (jobs.activeCount(userId) >= MAX_ACTIVE_JOBS_PER_USER) return CreateJobResult.TooManyJobs
        val job = jobs.create(
            base.copy(
                id = "job_" + UUID.randomUUID().toString().replace("-", ""),
                status = JobStatus.Queued,
                stage = JobStage.Queued,
                progress = 0,
                error = null,
                outputMediaId = null,
                createdAt = now,
                updatedAt = now,
                kind = JobKind.Edit,
                summary = null,
                startedAt = null,
                finishedAt = null,
                manual = timeline,
                options = base.options.copy(quality = OutputQuality.FullHD, fps = 30),
            ),
        )
        projects.update(project.copy(status = ProjectStatus.Editing, updatedAt = now))
        onQueued()
        runCatching { onManualEdit(userId, base, timeline) }
        return CreateJobResult.Success(job.toDto())
    }

    /** Stops a queued or running job. The project goes back to its last finished edit (or draft). */
    suspend fun cancel(userId: String, jobId: String): Boolean {
        val job = jobs.find(userId, jobId) ?: return false
        if (job.status != JobStatus.Queued && job.status != JobStatus.Running) return false
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        if (!jobs.markCancelled(job.id, now)) return false
        stopRunning(job.id)
        if (job.kind == JobKind.Edit) {
            projects.find(userId, job.projectId)?.let {
                val hasEdit = jobs.currentEdit(projects, userId, job.projectId) != null
                projects.update(it.copy(status = if (hasEdit) ProjectStatus.Ready else ProjectStatus.Draft, updatedAt = now))
            }
        }
        return true
    }

    /** What editing these clips will cost in AI minutes and about how long it takes. */
    suspend fun estimate(userId: String, mediaIds: List<String>, captions: Boolean): EstimateDto? {
        if (mediaIds.isEmpty() || mediaIds.size > MAX_EXTRA_CLIPS + 1) return null
        val files = mediaIds.map { media.find(userId, it) ?: return null }
        val seconds = files.sumOf { it.durationSeconds }
        val used = usage?.minutesUsed(userId) ?: 0
        val total = usage?.plan(userId)?.monthlyMinutes
        val minutes = if (usage != null && usage.counted(userId, files.first().id)) 0 else kotlin.math.ceil(seconds / 60.0).toInt()
        val left = if (total == null) 9999 else (total - used).coerceAtLeast(0)
        // Analysing ~0.12 s per second of footage, speech-to-text ~0.35, rendering ~0.45 (a modest server).
        val work = 8 + seconds * (0.12 + (if (captions) 0.35 else 0.08) + 0.45)
        return EstimateDto(seconds, minutes, left, minutes <= left, work.toInt())
    }

    /**
     * Renders the project's finished edit again at another size or frame rate. The same plan comes
     * out (the engine is deterministic and reuses the analysis), only sharper or smoother.
     */
    suspend fun export(userId: String, projectId: String, quality: OutputQuality, fps: Int): CreateJobResult {
        val last = jobs.currentEdit(projects, userId, projectId) ?: return CreateJobResult.ProjectNotFound
        if (fps != 30 && fps != 60) return CreateJobResult.InvalidInput(mapOf("fps" to "Pick 30 or 60 frames per second."))
        if (usage != null && quality.shortSide > usage.plan(userId).maxQuality.shortSide) return CreateJobResult.PlanRequired
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        if (jobs.activeCount(userId) >= MAX_ACTIVE_JOBS_PER_USER) return CreateJobResult.TooManyJobs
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
                summary = last.summary, // the export keeps the version's title and tags
                startedAt = null,
                finishedAt = null,
            ),
        )
        onQueued()
        return CreateJobResult.Success(job.toDto())
    }

    /** The suggestions and summary of a project's latest finished edit. */
    suspend fun latestSummary(userId: String, projectId: String): EditSummary? = jobs.currentEdit(projects, userId, projectId)?.summary

    /** The edit of [projectId] that's queued or running now (the newest), so the app can show its progress. */
    suspend fun activeEdit(userId: String, projectId: String): JobDto? =
        jobs.listForProject(userId, projectId)
            .filter { it.kind == JobKind.Edit && (it.status == JobStatus.Queued || it.status == JobStatus.Running) }
            .maxByOrNull { it.createdAt }
            ?.toDto()

    suspend fun get(userId: String, id: String): JobDto? {
        val job = jobs.find(userId, id) ?: return null
        val output = job.outputMediaId?.let { media.find(userId, it) }
        return job.toDto(outputDurationSeconds = output?.durationSeconds)
    }

    companion object {
        const val MAX_BRIEF_LENGTH = 2000
        const val MAX_SECONDS = 43_200
        const val MAX_EXTRA_CLIPS = 19
    }
}
