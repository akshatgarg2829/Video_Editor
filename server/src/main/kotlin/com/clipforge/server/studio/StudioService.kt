package com.clipforge.server.studio

import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.CaptionEdits
import com.clipforge.server.engine.CaptionLine
import com.clipforge.server.engine.EditPlanner
import com.clipforge.server.engine.EditTimeline
import com.clipforge.server.engine.TimelineClip
import com.clipforge.server.jobs.CreateJobRequest
import com.clipforge.server.jobs.CreateJobResult
import com.clipforge.server.jobs.EditJob
import com.clipforge.server.jobs.JobDto
import com.clipforge.server.jobs.JobKind
import com.clipforge.server.jobs.JobRepository
import com.clipforge.server.jobs.JobService
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.jobs.JobWorker
import com.clipforge.server.jobs.currentEdit
import com.clipforge.server.media.DownloadDto
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.media.MediaStatus
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.Project
import com.clipforge.server.projects.ProjectDto
import com.clipforge.server.projects.ProjectRepository
import com.clipforge.server.projects.ProjectStatus
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.projects.toDto
import com.clipforge.server.storage.FileStorage
import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.VideoProcessor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil

/** Reply to `GET /api/v1/projects/{id}/timeline`: everything the Editor's timeline needs. */
@Serializable
data class TimelineDto(
    val projectId: String,
    /** The edit version this timeline is (the project's current one). */
    val versionId: String,
    val aspectRatio: AspectRatio,
    val sourceSeconds: Double,
    val outputSeconds: Double,
    /** Loudness of the footage, 0–1, one value every [waveformStep] seconds (the sound wave drawing). */
    val waveform: List<Float>,
    val waveformStep: Double,
    /** One JPEG with [filmstripFrames] little pictures evenly across the footage, or null. */
    val filmstripUrl: String? = null,
    val filmstripFrames: Int = 0,
    /** "Before": the original footage (joined, for several clips). */
    val sourceUrl: String? = null,
    /** "After": this edit. */
    val editUrl: String? = null,
    val burnedCaptions: Boolean = false,
    val timeline: EditTimeline,
    /** What's said, line by line, on the footage's timeline (with the user's corrections). */
    val captions: List<CaptionLine>,
    val expiresAt: String,
)

/** One entry of `GET /api/v1/projects/{id}/versions`. */
@Serializable
data class VersionDto(
    val id: String,
    val createdAt: String,
    /** "AI edit", "Your edit" or "AI edit (Claude)". */
    val label: String,
    val detail: String,
    val durationSeconds: Int,
    val current: Boolean,
    val thumbnailUrl: String? = null,
)

@Serializable data class VersionListDto(val versions: List<VersionDto>)
@Serializable data class DeleteProjectsRequest(val ids: List<String>)
@Serializable data class DeletedDto(val deleted: Int)

/** Body of `POST /api/v1/projects/{id}/variants`: the same footage edited for another format. */
@Serializable data class VariantRequest(val type: ProjectType, val aspectRatio: AspectRatio? = null, val targetSeconds: Int? = null)
@Serializable data class VariantDto(val project: ProjectDto, val job: JobDto)

/** Body of `POST /api/v1/projects/{id}/cover`. */
@Serializable data class CoverRequest(val atSeconds: Double = 0.0, val text: String = "", val look: String = "bold")

sealed interface StudioResult<out T> {
    data class Success<T>(val value: T) : StudioResult<T>
    data object NotFound : StudioResult<Nothing>
    data class Invalid(val message: String) : StudioResult<Nothing>
    data class Job(val result: CreateJobResult) : StudioResult<Nothing>
}

/**
 * The Editor and the project tools around it: the timeline (with the sound wave, a filmstrip and
 * the caption lines), versions of the edit, duplicating, other formats from the same footage,
 * and cover pictures.
 */
class StudioService(
    private val projects: ProjectRepository,
    private val jobs: JobRepository,
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val processor: VideoProcessor,
    private val jobService: JobService,
    private val clock: Clock,
    private val linkTtlSeconds: Long,
    private val thumbnailLink: (String) -> String?,
    private val workDir: Path,
) {
    private val log = LoggerFactory.getLogger(StudioService::class.java)
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun timeline(userId: String, projectId: String): StudioResult<TimelineDto> {
        val project = projects.find(userId, projectId) ?: return StudioResult.NotFound
        val job = jobs.currentEdit(projects, userId, projectId) ?: return StudioResult.Invalid("This project has no finished edit yet.")
        val analysis = loadAnalysis(userId, job)
        val footage = media.find(userId, job.mediaId)
        val sourceSeconds = analysis?.info?.duration
            ?: (listOf(job.mediaId) + job.options.extraMediaIds).sumOf { media.find(userId, it)?.durationSeconds ?: 0 }.toDouble()
        val timeline = job.summary?.timeline ?: EditTimeline(listOf(TimelineClip(0.0, sourceSeconds)))
        val expires = clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(linkTtlSeconds)
        val sourceId = JobWorker.sourceIdOf(job)
        val sourceUrl = if (job.options.extraMediaIds.isEmpty()) {
            footage?.takeIf { it.status == MediaStatus.Ready }?.let { storage.presignDownload(it.storageKey, it.contentType, expires) }
        } else {
            JobWorker.joinedSourceKey(userId, sourceId).takeIf { storage.sizeOf(it) != null }?.let { storage.presignDownload(it, "video/mp4", expires) }
        }
        val output = job.outputMediaId?.let { media.find(userId, it) }
        val filmstripKey = JobWorker.filmstripKey(userId, sourceId)
        val (wave, step) = waveform(analysis)
        return StudioResult.Success(
            TimelineDto(
                projectId = project.id,
                versionId = job.id,
                aspectRatio = job.aspectRatio,
                sourceSeconds = sourceSeconds,
                outputSeconds = timeline.outputSeconds,
                waveform = wave,
                waveformStep = step,
                filmstripUrl = filmstripKey.takeIf { storage.sizeOf(it) != null }?.let { storage.presignDownload(it, "image/jpeg", expires) },
                filmstripFrames = JobWorker.FILMSTRIP_FRAMES,
                sourceUrl = sourceUrl,
                editUrl = output?.let { storage.presignDownload(it.storageKey, it.contentType, expires) },
                burnedCaptions = output?.burnedCaptions ?: false,
                timeline = timeline,
                captions = analysis?.let { CaptionEdits.lines(EditPlanner().trusted(it, job.toEditRequest()).words, timeline.clips, timeline.captionEdits) } ?: emptyList(),
                expiresAt = expires.toString(),
            ),
        )
    }

    suspend fun versions(userId: String, projectId: String): StudioResult<VersionListDto> {
        projects.find(userId, projectId) ?: return StudioResult.NotFound
        val current = jobs.currentEdit(projects, userId, projectId)?.id
        val list = jobs.listForProject(userId, projectId)
            .filter { it.kind == JobKind.Edit && it.status == JobStatus.Done && it.outputMediaId != null }
            .take(MAX_VERSIONS)
            .map { job ->
                val s = job.summary
                VersionDto(
                    id = job.id,
                    createdAt = (job.finishedAt ?: job.updatedAt).toString(),
                    label = when (s?.planner) {
                        "manual" -> "Your edit"
                        "claude" -> "AI edit (Claude)"
                        else -> "AI edit"
                    },
                    detail = s?.actions?.firstOrNull() ?: "",
                    durationSeconds = job.outputMediaId?.let { media.find(userId, it)?.durationSeconds } ?: 0,
                    current = job.id == current,
                    thumbnailUrl = thumbKey(job).takeIf { storage.sizeOf(it) != null }?.let(thumbnailLink),
                )
            }
        return StudioResult.Success(VersionListDto(list))
    }

    /** Makes an earlier version the one shown, played and exported. */
    suspend fun restore(userId: String, projectId: String, jobId: String): StudioResult<ProjectDto> {
        val project = projects.find(userId, projectId) ?: return StudioResult.NotFound
        val job = jobs.find(userId, jobId)?.takeIf { it.projectId == projectId && it.kind == JobKind.Edit && it.status == JobStatus.Done }
            ?: return StudioResult.NotFound
        val duration = job.outputMediaId?.let { media.find(userId, it)?.durationSeconds } ?: project.durationSeconds
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val changed = project.copy(currentJobId = job.id, durationSeconds = duration, status = ProjectStatus.Ready, updatedAt = now)
        projects.update(changed)
        thumbKey(job).takeIf { storage.sizeOf(it) != null }?.let { projects.setThumbnail(userId, projectId, it) }
        return StudioResult.Success(projects.find(userId, projectId)!!.dto())
    }

    /** A copy of the project with its current edit, to try changes without touching the original. */
    suspend fun duplicate(userId: String, projectId: String): StudioResult<ProjectDto> {
        val project = projects.find(userId, projectId) ?: return StudioResult.NotFound
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val copyId = "prj_" + UUID.randomUUID().toString().replace("-", "")
        val base = jobs.currentEdit(projects, userId, projectId)
        val copy = project.copy(
            id = copyId,
            title = (project.title.take(ProjectTitleRoom) + " (copy)"),
            status = if (base != null) ProjectStatus.Ready else ProjectStatus.Draft,
            createdAt = now,
            updatedAt = now,
            currentJobId = null,
        )
        projects.create(copy)
        if (base != null) {
            val jobId = "job_" + UUID.randomUUID().toString().replace("-", "")
            jobs.create(base.copy(id = jobId, projectId = copyId, createdAt = now, updatedAt = now))
            jobs.markDone(jobId, base.outputMediaId!!, now, base.summary)
            projects.update(copy.copy(currentJobId = jobId))
        }
        project.thumbnailKey?.let { projects.setThumbnail(userId, copyId, it) }
        return StudioResult.Success(projects.find(userId, copyId)!!.dto())
    }

    suspend fun deleteMany(userId: String, ids: List<String>): Int =
        ids.distinct().take(200).count { projects.delete(userId, it) }

    /** Edits the same footage for another format (e.g. a vertical Short from a YouTube video) as a new project. */
    suspend fun variant(userId: String, projectId: String, request: VariantRequest): StudioResult<VariantDto> {
        val project = projects.find(userId, projectId) ?: return StudioResult.NotFound
        val base = jobs.currentEdit(projects, userId, projectId) ?: jobs.listForProject(userId, projectId).firstOrNull()
            ?: return StudioResult.Invalid("Upload a video for this project first.")
        val aspect = request.aspectRatio ?: when (request.type) {
            ProjectType.Shorts -> AspectRatio.Portrait
            else -> AspectRatio.Landscape
        }
        val suffix = when (request.type) {
            ProjectType.Shorts -> "Short"
            ProjectType.YouTube -> "YouTube"
            ProjectType.Gaming -> "Gaming"
            ProjectType.Podcast -> "Podcast"
        }
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val newProject = Project(
            id = "prj_" + UUID.randomUUID().toString().replace("-", ""),
            userId = userId,
            title = project.title.take(ProjectTitleRoom) + " · $suffix",
            type = request.type,
            status = ProjectStatus.Draft,
            aspectRatio = aspect,
            durationSeconds = project.sourceDurationSeconds,
            sourceDurationSeconds = project.sourceDurationSeconds,
            createdAt = now,
            updatedAt = now,
            thumbnailKey = project.thumbnailKey,
            folder = project.folder,
        )
        projects.create(newProject)
        val o = base.options
        val result = jobService.create(
            userId,
            CreateJobRequest(
                projectId = newProject.id,
                mediaId = base.mediaId,
                aspectRatio = aspect,
                targetSeconds = request.targetSeconds ?: if (request.type == ProjectType.Shorts) 60 else null,
                removeSilences = base.removeSilences,
                captions = base.captions || request.type == ProjectType.Shorts,
                brief = base.brief,
                type = request.type,
                removeFillers = o.removeFillers,
                captionStyle = o.captionStyle,
                hypeFx = o.hypeFx,
                music = o.music,
                colorGrade = o.colorGrade,
                cleanAudio = o.cleanAudio,
                extraMediaIds = o.extraMediaIds,
                language = o.language,
            ),
        )
        return when (result) {
            is CreateJobResult.Success -> StudioResult.Success(VariantDto(projects.find(userId, newProject.id)!!.dto(), result.job))
            else -> {
                projects.delete(userId, newProject.id)
                StudioResult.Job(result)
            }
        }
    }

    /** A cover picture from the current edit (or the footage), with big text, saved for the user to download. */
    suspend fun cover(userId: String, projectId: String, request: CoverRequest): StudioResult<DownloadDto> {
        val project = projects.find(userId, projectId) ?: return StudioResult.NotFound
        if (request.text.length > 60) return StudioResult.Invalid("Keep the cover text under 60 characters.")
        val look = request.look.takeIf { it in setOf("bold", "clean", "gaming") } ?: "bold"
        val job = jobs.currentEdit(projects, userId, projectId)
        val file = (job?.outputMediaId ?: jobs.listForProject(userId, projectId).firstOrNull()?.mediaId)?.let { media.find(userId, it) }
            ?.takeIf { it.status == MediaStatus.Ready } ?: return StudioResult.Invalid("Upload a video for this project first.")
        val (w, h) = when (project.aspectRatio) {
            AspectRatio.Portrait -> 1080 to 1920
            AspectRatio.Square -> 1080 to 1080
            AspectRatio.Landscape -> 1280 to 720
        }
        Files.createDirectories(workDir)
        val folder = Files.createTempDirectory(workDir, "cover")
        try {
            val video = folder.resolve("video")
            storage.download(file.storageKey, video)
            val at = request.atSeconds.coerceIn(0.0, (file.durationSeconds - 0.2).coerceAtLeast(0.0))
            val jpeg = folder.resolve("cover.jpg")
            processor.cover(video, at, request.text.trim(), look, w, h, folder, jpeg)
            val key = "covers/$userId/" + UUID.randomUUID().toString().replace("-", "")
            storage.upload(key, jpeg, "image/jpeg")
            val expires = clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(linkTtlSeconds)
            val name = project.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "clipforge" } + "_cover.jpg"
            return StudioResult.Success(DownloadDto(storage.presignDownload(key, "image/jpeg", expires), name, Files.size(jpeg), expires.toString()))
        } catch (e: VideoProcessingException) {
            return StudioResult.Invalid(e.message ?: "Couldn't make the cover picture.")
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    private fun Project.dto() = toDto(thumbnailUrl = thumbnailKey?.let(thumbnailLink))

    private fun thumbKey(job: EditJob) = "thumbs/${job.userId}/${job.id.removePrefix("job_")}_edit"

    private suspend fun loadAnalysis(userId: String, job: EditJob): Analysis? {
        val key = JobWorker.analysisKey(userId, job)
        if (storage.sizeOf(key) == null) return null
        Files.createDirectories(workDir)
        val file = Files.createTempFile(workDir, "analysis", ".json")
        return try {
            storage.download(key, file)
            json.decodeFromString(Analysis.serializer(), Files.readString(file))
        } catch (e: Exception) {
            log.warn("Couldn't read analysis {}: {}", key, e.message)
            null
        } finally {
            Files.deleteIfExists(file)
        }
    }

    /** Loudness in dB → 0–1, averaged down to at most [MAX_WAVE_POINTS] values. */
    private fun waveform(analysis: Analysis?): Pair<List<Float>, Double> {
        val values = analysis?.loudness?.values ?: return emptyList<Float>() to 0.5
        val step = analysis.loudness.step
        if (values.isEmpty()) return emptyList<Float>() to step
        val group = ceil(values.size / MAX_WAVE_POINTS.toDouble()).toInt().coerceAtLeast(1)
        val wave = values.chunked(group).map { chunk -> ((chunk.average() + 60) / 60).coerceIn(0.0, 1.0).toFloat() }
        return wave to step * group
    }

    companion object {
        const val MAX_VERSIONS = 20
        const val MAX_WAVE_POINTS = 800
        /** Title room left for " (copy)" / " · Short" within the 120-character limit. */
        private const val ProjectTitleRoom = 110
    }
}

