package com.clipforge.server.jobs

import com.clipforge.server.captions.CaptionRepository
import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.PromptReader
import com.clipforge.server.notifications.NotificationKind
import com.clipforge.server.notifications.Notifier
import com.clipforge.server.video.ProcessedVideo
import kotlinx.serialization.json.Json
import com.clipforge.server.media.Media
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.media.MediaStatus
import com.clipforge.server.projects.ProjectRepository
import com.clipforge.server.projects.ProjectStatus
import com.clipforge.server.storage.FileStorage
import com.clipforge.server.video.ProcessingStep
import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.VideoProcessor
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.temporal.ChronoUnit
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs queued edit jobs in the background, one at a time.
 *
 * It's a loop: take the oldest queued job, run it, repeat. When the queue is empty it sleeps
 * until [wakeUp] is called (a job was just queued) or a few seconds pass. Each job:
 *
 * 1. copies the footage from storage into a temporary folder,
 * 2. lets the [VideoProcessor] (the AI edit engine) analyse, plan and render it, saving stage and
 *    progress in the database as it goes; the footage's analysis is saved for the next edit,
 * 3. stores the result as a new media file with its captions, a thumbnail of the best moment and
 *    the engine's summary, marks the project ready, and adds a notification.
 *
 * Export jobs run the same edit again at another size or frame rate.
 *
 * Any error marks the job failed with a message for the user; the worker carries on.
 */
class JobWorker(
    private val jobs: JobRepository,
    private val projects: ProjectRepository,
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val processor: VideoProcessor,
    private val clock: Clock,
    /** Where temporary files go while a job runs (deleted afterwards). */
    private val workDir: Path,
    private val captions: CaptionRepository,
    /** Where "your edit is ready" goes (the Notifications screen, and email); null in tests that don't need it. */
    private val notifications: Notifier? = null,
    private val idleCheckMillis: Long = 3_000,
    /** Where a running edit reports what it's doing, for the app's live view; null in tests that don't need it. */
    private val live: com.clipforge.server.engine.LiveBoard? = null,
) {
    private val log = LoggerFactory.getLogger(JobWorker::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private var loop: Job? = null

    fun start() {
        Files.createDirectories(workDir)
        loop = scope.launch {
            val requeued = jobs.requeueRunning(now())
            if (requeued > 0) log.info("Re-queued {} job(s) interrupted by a restart", requeued)
            while (isActive) {
                val job = jobs.claimNext(now())
                if (job == null) {
                    withTimeoutOrNull(idleCheckMillis) { signal.receive() }
                } else {
                    // Its own coroutine, so the user can cancel this job without stopping the worker.
                    val handle = scope.launch { run(job) }
                    running = job.id to handle
                    handle.join()
                    running = null
                }
            }
        }
    }

    @Volatile private var running: Pair<String, Job>? = null

    /** Stops [jobId] if it's the one running now (FFmpeg and Whisper are stopped too). */
    fun cancel(jobId: String): Boolean {
        val current = running ?: return false
        if (current.first != jobId) return false
        current.second.cancel(CancellationException("Cancelled by the user"))
        return true
    }

    /** A job was queued: start now rather than at the next check. */
    fun wakeUp() {
        signal.trySend(Unit)
    }

    /** Stops the worker and waits until it has really stopped (before the database closes). */
    fun stop() {
        runBlocking { loop?.cancelAndJoin() }
        scope.cancel()
    }

    /** Runs [job] with its live state in the coroutine context, so everything it calls can report to it. */
    private suspend fun run(job: EditJob) {
        val state = live?.start(job.id, job.userId) ?: return runJob(job)
        state.log(if (job.kind == JobKind.Edit) "Edit started" else "Export started")
        try {
            kotlinx.coroutines.withContext(com.clipforge.server.engine.LiveSink(state)) { runJob(job) }
        } catch (e: CancellationException) {
            if (state.finishedAt == null) state.finish("Cancelled.")
            throw e
        }
    }

    private suspend fun runJob(job: EditJob) {
        val live = com.clipforge.server.engine.liveState()
        log.info("Job {} started ({} {})", job.id, job.kind.dbValue, job.type.dbValue)
        val folder = Files.createTempDirectory(workDir, job.id)
        try {
            val footage = media.find(job.userId, job.mediaId) ?: throw VideoProcessingException("The video was deleted.")
            report(job, JobStage.Analysing, 0.0)
            val input = folder.resolve("input")
            live?.log("Getting the footage (${footage.sizeBytes / 1_000_000} MB)")
            storage.download(footage.storageKey, input)
            // Several clips: join them into one video first, noting where each starts (a montage keeps to them).
            var clipStarts = emptyList<Double>()
            if (job.options.extraMediaIds.isNotEmpty()) {
                val parts = mutableListOf(folder.resolve("part0").also { Files.move(input, it) })
                job.options.extraMediaIds.forEachIndexed { i, id ->
                    val more = media.find(job.userId, id) ?: throw VideoProcessingException("One of the clips was deleted.")
                    val part = folder.resolve("part${i + 1}")
                    storage.download(more.storageKey, part)
                    parts.add(part)
                }
                live?.log("Joining ${parts.size} clips into one video")
                val lengths = parts.map { processor.durationOf(it) }
                if (lengths.all { it > 0 }) clipStarts = lengths.runningFold(0.0) { a, b -> a + b }.dropLast(1)
                processor.join(parts, input)
                parts.forEach { Files.deleteIfExists(it) }
                // Kept so the Editor can show the joined footage ("before") next to the edit.
                val joinedKey = joinedSourceKey(job.userId, sourceIdOf(job))
                if (storage.sizeOf(joinedKey) == null) storage.upload(joinedKey, input, "video/mp4")
            }

            // The footage's measurements from an earlier edit, if any: re-edits skip straight to planning.
            val base = if (job.manual != null) jobs.currentEdit(projects, job.userId, job.projectId)?.summary else null
            val request = job.toEditRequest().copy(base = base, clipStarts = clipStarts)
            val cacheKey = analysisKey(job.userId, sourceId(job), request)
            val cached = loadAnalysis(cacheKey, folder)
            if (cached == null && job.kind == JobKind.Edit) makeThumbnail(job, input, folder, "src", 1.0)

            val output = folder.resolve("edit.mp4")
            val result = processor.process(input, output, request, folder, cached) { step, fraction ->
                report(job, step.toStage(), fraction)
            }
            if (cached == null) result.analysis?.let { saveAnalysis(cacheKey, it, folder) }

            report(job, JobStage.Saving, 0.0)
            live?.rendering(null)
            live?.log("Saving the result" + if (result.extras.isNotEmpty()) " (${result.extras.size + 1} videos)" else "")
            val outputId = "med_" + job.id.removePrefix("job_")
            val key = "media/${job.userId}/$outputId"
            storage.upload(key, output, "video/mp4")
            val now = now()
            val project = projects.find(job.userId, job.projectId)
            val title = project?.title ?: footage.fileName.substringBeforeLast('.')
            media.create(
                Media(
                    id = outputId,
                    userId = job.userId,
                    fileName = when (job.kind) {
                        JobKind.Edit -> footage.fileName.substringBeforeLast('.') + if (result.summary.shorts.isNotEmpty()) "_short1.mp4" else "_edit.mp4"
                        JobKind.Export -> title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "clipforge" } + "_${job.options.quality.shortSide}p.mp4"
                    },
                    contentType = "video/mp4",
                    sizeBytes = result.sizeBytes,
                    durationSeconds = result.durationSeconds,
                    storageKey = key,
                    status = MediaStatus.Ready,
                    createdAt = now,
                    uploadedAt = now,
                    burnedCaptions = result.burnedCaptions,
                ),
            )
            if (job.kind == JobKind.Edit) {
                makeThumbnail(job, output, folder, "edit", result.thumbnailAt) // the best moment of the finished edit
                // After the media row exists: the captions table points at it.
                result.captions?.let { captions.save(job.userId, outputId, it, now) }
                projects.find(job.userId, job.projectId)?.let {
                    // The new version becomes the one shown.
                    projects.update(it.copy(status = ProjectStatus.Ready, durationSeconds = result.durationSeconds, currentJobId = job.id, updatedAt = now))
                }
                makeFilmstrip(job, input, folder, result.analysis?.info?.duration ?: cached?.info?.duration)
            }
            // "Make 10 Shorts": Shorts 2…N are saved as their own videos; the summary lists every one.
            var summary = result.summary
            if (job.kind == JobKind.Edit && summary.shorts.isNotEmpty()) {
                val ids = mutableMapOf(1 to outputId)
                result.extras.forEachIndexed { i, extra ->
                    val n = i + 2
                    val id = "${outputId}_s$n"
                    val extraKey = "media/${job.userId}/$id"
                    storage.upload(extraKey, extra.path, "video/mp4")
                    media.create(
                        Media(
                            id = id,
                            userId = job.userId,
                            fileName = footage.fileName.substringBeforeLast('.') + "_short$n.mp4",
                            contentType = "video/mp4",
                            sizeBytes = extra.sizeBytes,
                            durationSeconds = extra.durationSeconds,
                            storageKey = extraKey,
                            status = MediaStatus.Ready,
                            createdAt = now,
                            uploadedAt = now,
                            burnedCaptions = result.burnedCaptions,
                        ),
                    )
                    ids[n] = id
                }
                summary = summary.copy(shorts = summary.shorts.map { it.copy(mediaId = ids[it.index]) })
            }
            jobs.markDone(job.id, outputId, now, summary.takeIf { job.kind == JobKind.Edit })
            notify(job, if (job.kind == JobKind.Edit) NotificationKind.EditReady else NotificationKind.ExportReady, title, result)
            log.info("Job {} done: {} s, {} bytes", job.id, result.durationSeconds, result.sizeBytes)
            live?.log("Done: ${com.clipforge.server.engine.Summarizer.clock(result.durationSeconds.toDouble())}" + if (result.extras.isNotEmpty()) " (+${result.extras.size} more Shorts)" else "")
            live?.finish(null)
        } catch (e: CancellationException) {
            throw e // server stopping: the job stays "running" and is re-queued on the next start
        } catch (e: Exception) {
            log.warn("Job {} failed", job.id, e)
            val message = (e as? VideoProcessingException)?.message ?: "Something went wrong while editing. Please try again."
            live?.log("Failed: $message")
            live?.finish(message)
            try {
                jobs.markFailed(job.id, message, now())
                if (job.kind == JobKind.Edit) {
                    projects.find(job.userId, job.projectId)?.let {
                        projects.update(it.copy(status = if (jobs.latestDone(job.userId, job.projectId) != null) ProjectStatus.Ready else ProjectStatus.Draft, updatedAt = now()))
                    }
                }
                notifications?.notify(job.userId, NotificationKind.EditFailed, "Your edit didn't finish", message, job.projectId, now())
            } catch (saveError: Exception) {
                // e.g. the database is unreachable: the job stays "running" and is re-queued on the next start
                log.warn("Couldn't record that job {} failed", job.id, saveError)
            }
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    private suspend fun notify(job: EditJob, kind: NotificationKind, title: String, result: ProcessedVideo) {
        val repo = notifications ?: return
        try {
            val minutes = result.durationSeconds / 60
            val seconds = result.durationSeconds % 60
            val length = if (minutes > 0) "${minutes}m ${seconds}s" else "${seconds}s"
            when (kind) {
                NotificationKind.ExportReady -> repo.notify(job.userId, kind, "Export ready: $title", "${job.options.quality.shortSide}p, ${job.options.fps} fps, $length. Tap to save it to your phone.", job.projectId, now())
                else -> repo.notify(
                    job.userId, kind, "Your edit is ready: $title",
                    (result.summary.actions.firstOrNull { it.startsWith("Cut") || it.startsWith("Picked") } ?: "Finished: $length.").take(300),
                    job.projectId, now(),
                )
            }
        } catch (e: Exception) {
            log.warn("Job {}: couldn't add a notification ({})", job.id, e.message)
        }
    }

    /** The footage's id; for joined clips, the first id plus a short fingerprint of the others. */
    private fun sourceId(job: EditJob): String = sourceIdOf(job)

    /**
     * The Editor's strip of little pictures across the footage, made once per footage.
     * Nice-to-have: if it fails, the timeline just shows plain clips.
     */
    private suspend fun makeFilmstrip(job: EditJob, footage: Path, folder: Path, duration: Double?) {
        if (duration == null || duration <= 0) return
        try {
            val key = filmstripKey(job.userId, sourceId(job))
            if (storage.sizeOf(key) != null) return
            val jpeg = folder.resolve("filmstrip.jpg")
            if (processor.filmstrip(footage, duration, FILMSTRIP_FRAMES, jpeg)) storage.upload(key, jpeg, "image/jpeg")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Job {}: no filmstrip ({})", job.id, e.message)
        }
    }

    /** Analysis depends on the footage, and on the language and filler setting given to speech-to-text. */
    private fun analysisKey(userId: String, mediaId: String, request: EditRequest): String {
        val language = PromptReader.read(request.brief).language ?: request.language.takeIf { it != "auto" } ?: "auto"
        // Storage keys are letters, digits, "_", "-" and "/" only (no dots).
        return "analysis/$userId/${mediaId}_${language}_${if (request.removeFillers) "v" else "c"}$ANALYSIS_VERSION"
    }

    private suspend fun loadAnalysis(key: String, folder: Path): Analysis? = try {
        if (storage.sizeOf(key) == null) {
            null
        } else {
            val file = folder.resolve("analysis.json")
            storage.download(key, file)
            analysisJson.decodeFromString(Analysis.serializer(), Files.readString(file))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        log.warn("Couldn't read the saved analysis {} ({}): analysing again", key, e.message)
        null
    }

    private suspend fun saveAnalysis(key: String, analysis: Analysis, folder: Path) {
        try {
            val file = folder.resolve("analysis-out.json")
            Files.writeString(file, analysisJson.encodeToString(Analysis.serializer(), analysis))
            storage.upload(key, file, "application/json")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Couldn't save the analysis ({})", e.message)
        }
    }

    /**
     * Takes one frame of [video], stores it and points the project at it. A thumbnail is a
     * nice-to-have: if it fails, the edit carries on without one.
     */
    private suspend fun makeThumbnail(job: EditJob, video: Path, folder: Path, which: String, atSeconds: Double) {
        try {
            val jpeg = folder.resolve("thumb_$which.jpg")
            processor.thumbnail(video, atSeconds, jpeg)
            val key = "thumbs/${job.userId}/${job.id.removePrefix("job_")}_$which"
            storage.upload(key, jpeg, "image/jpeg")
            projects.setThumbnail(job.userId, job.projectId, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Job {}: no thumbnail ({})", job.id, e.message)
        }
    }

    private var lastReport = 0L
    private var lastProgress = -1

    /** Saves progress, but at most twice a second: the app checks about once a second anyway. */
    private suspend fun report(job: EditJob, stage: JobStage, fraction: Double) {
        val progress = stage.overall(fraction)
        val nowMillis = clock.millis()
        val stageStart = fraction == 0.0 || fraction >= 1.0
        if (progress == lastProgress && !stageStart) return
        if (!stageStart && nowMillis - lastReport < 500) return
        lastReport = nowMillis
        lastProgress = progress
        com.clipforge.server.engine.liveState()?.step(stage.dbValue, progress)
        jobs.updateProgress(job.id, stage, progress, now())
    }

    private fun ProcessingStep.toStage() = when (this) {
        ProcessingStep.Analysing -> JobStage.Analysing
        ProcessingStep.Transcribing -> JobStage.Transcribing
        ProcessingStep.Planning -> JobStage.Planning
        ProcessingStep.Rendering -> JobStage.Rendering
    }

    private val analysisJson = Json { ignoreUnknownKeys = true }

    companion object {
        const val FILMSTRIP_FRAMES = 24

        /** Bumped when the analysis measures something new, so older saved analyses are redone. */
        private const val ANALYSIS_VERSION = "_a5"

        fun filmstripKey(userId: String, sourceId: String) = "filmstrip/$userId/$sourceId"
        fun joinedSourceKey(userId: String, sourceId: String) = "sources/$userId/$sourceId"

        /** Where a footage's analysis is saved (same rule as the worker uses). */
        fun analysisKey(userId: String, job: EditJob): String {
            val request = job.toEditRequest()
            val language = PromptReader.read(request.brief).language ?: request.language.takeIf { it != "auto" } ?: "auto"
            return "analysis/$userId/${sourceIdOf(job)}_${language}_${if (request.removeFillers) "v" else "c"}$ANALYSIS_VERSION"
        }

        fun sourceIdOf(job: EditJob): String =
            if (job.options.extraMediaIds.isEmpty()) job.mediaId else job.mediaId + "_" + Integer.toHexString(job.options.extraMediaIds.joinToString(",").hashCode())
    }

    private fun now() = clock.instant().truncatedTo(ChronoUnit.MILLIS)
}
