package com.clipforge.server.jobs

import com.clipforge.server.captions.CaptionRepository
import com.clipforge.server.captions.Transcriber
import com.clipforge.server.captions.Transcript
import com.clipforge.server.media.Media
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.media.MediaStatus
import com.clipforge.server.projects.ProjectRepository
import com.clipforge.server.projects.ProjectStatus
import com.clipforge.server.storage.FileStorage
import com.clipforge.server.video.EditRequest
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
 * 2. lets the [VideoProcessor] edit it, saving stage and progress in the database as it goes,
 * 3. if the job asks for captions, lets the [Transcriber] write down what's said in the edit,
 * 4. stores the result as a new media file (with its captions) and marks the project ready.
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
    /** Speech-to-text, or null when it isn't set up (jobs then finish without captions). */
    private val transcriber: Transcriber?,
    private val idleCheckMillis: Long = 3_000,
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
                    run(job)
                }
            }
        }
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

    private suspend fun run(job: EditJob) {
        log.info("Job {} started", job.id)
        val folder = Files.createTempDirectory(workDir, job.id)
        try {
            val footage = media.find(job.userId, job.mediaId) ?: throw VideoProcessingException("The video was deleted.")
            report(job, JobStage.Analysing, 0.0)
            val input = folder.resolve("input")
            storage.download(footage.storageKey, input)
            makeThumbnail(job, input, folder, "src") // the project shows a frame while it's being edited

            val output = folder.resolve("edit.mp4")
            val result = processor.process(input, output, EditRequest(job.aspectRatio, job.targetSeconds, job.removeSilences)) { step, fraction ->
                report(job, step.toStage(), fraction)
            }

            // Captions are made from the *edited* video, so their timings match what the user plays.
            val transcript = if (job.captions) makeCaptions(job, output, folder) else null

            report(job, JobStage.Saving, 0.0)
            val outputId = "med_" + job.id.removePrefix("job_")
            val key = "media/${job.userId}/$outputId"
            storage.upload(key, output, "video/mp4")
            makeThumbnail(job, output, folder, "edit") // then a frame of the finished edit
            val now = now()
            media.create(
                Media(
                    id = outputId,
                    userId = job.userId,
                    fileName = footage.fileName.substringBeforeLast('.') + "_edit.mp4",
                    contentType = "video/mp4",
                    sizeBytes = result.sizeBytes,
                    durationSeconds = result.durationSeconds,
                    storageKey = key,
                    status = MediaStatus.Ready,
                    createdAt = now,
                    uploadedAt = now,
                ),
            )
            // After the media row exists: the captions table points at it.
            transcript?.let { captions.save(job.userId, outputId, it, now) }
            projects.find(job.userId, job.projectId)?.let {
                projects.update(it.copy(status = ProjectStatus.Ready, durationSeconds = result.durationSeconds, updatedAt = now))
            }
            jobs.markDone(job.id, outputId, now)
            log.info("Job {} done: {} s, {} bytes", job.id, result.durationSeconds, result.sizeBytes)
        } catch (e: CancellationException) {
            throw e // server stopping: the job stays "running" and is re-queued on the next start
        } catch (e: Exception) {
            log.warn("Job {} failed", job.id, e)
            val message = (e as? VideoProcessingException)?.message ?: "Something went wrong while editing. Please try again."
            try {
                jobs.markFailed(job.id, message, now())
                projects.find(job.userId, job.projectId)?.let {
                    projects.update(it.copy(status = ProjectStatus.Draft, updatedAt = now()))
                }
            } catch (saveError: Exception) {
                // e.g. the database is unreachable: the job stays "running" and is re-queued on the next start
                log.warn("Couldn't record that job {} failed", job.id, saveError)
            }
        } finally {
            folder.toFile().deleteRecursively()
        }
    }

    /**
     * Takes one frame of [video], stores it and points the project at it. A thumbnail is a
     * nice-to-have: if it fails, the edit carries on without one.
     */
    private suspend fun makeThumbnail(job: EditJob, video: Path, folder: Path, which: String) {
        try {
            val jpeg = folder.resolve("thumb_$which.jpg")
            processor.thumbnail(video, jpeg)
            val key = "thumbs/${job.userId}/${job.id.removePrefix("job_")}_$which"
            storage.upload(key, jpeg, "image/jpeg")
            projects.setThumbnail(job.userId, job.projectId, key)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Job {}: no thumbnail ({})", job.id, e.message)
        }
    }

    /**
     * Listens to the edited [video] and returns its captions. Like thumbnails, captions are a
     * nice-to-have: if Whisper isn't set up or fails, the edit still finishes, without captions.
     */
    private suspend fun makeCaptions(job: EditJob, video: Path, folder: Path): Transcript? {
        if (transcriber == null) {
            log.warn("Job {}: captions were asked for, but Whisper isn't set up (see WHISPER_MODEL in server/README.md)", job.id)
            return null
        }
        report(job, JobStage.Captions, 0.0)
        return try {
            val captionsDir = Files.createDirectories(folder.resolve("captions"))
            transcriber.transcribe(video, captionsDir).also {
                log.info("Job {}: {} caption line(s), language {}", job.id, it.segments.size, it.language)
                report(job, JobStage.Captions, 1.0)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Job {}: no captions ({})", job.id, e.message)
            null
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
        jobs.updateProgress(job.id, stage, progress, now())
    }

    private fun ProcessingStep.toStage() = when (this) {
        ProcessingStep.Analysing -> JobStage.Analysing
        ProcessingStep.FindingSilences -> JobStage.FindingSilences
        ProcessingStep.Cutting -> JobStage.Cutting
        ProcessingStep.Rendering -> JobStage.Rendering
    }

    private fun now() = clock.instant().truncatedTo(ChronoUnit.MILLIS)
}
