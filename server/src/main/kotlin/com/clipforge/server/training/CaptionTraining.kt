package com.clipforge.server.training

import com.clipforge.server.auth.UserRepository
import com.clipforge.server.db.CaptionSamplesTable
import com.clipforge.server.db.query
import com.clipforge.server.engine.CaptionLine
import com.clipforge.server.engine.EditTimeline
import com.clipforge.server.jobs.EditJob
import com.clipforge.server.jobs.JobRepository
import com.clipforge.server.jobs.JobWorker
import com.clipforge.server.jobs.currentEdit
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.projects.ProjectRepository
import com.clipforge.server.storage.FileStorage
import com.clipforge.server.studio.StudioResult
import com.clipforge.server.studio.StudioService
import com.clipforge.server.video.VideoProcessor
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.slf4j.LoggerFactory
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock
import java.time.ZoneOffset
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.roundToInt

/** Reply to `GET /api/v1/training/captions`. */
@Serializable
data class TrainingStatsDto(
    /** This account's caption fixes are being collected (it's listed in TRAINING_COLLECT_EMAILS). */
    val enabled: Boolean,
    val samples: Int,
    val corrected: Int,
    val confirmed: Int,
    /** Total length of the speech, in seconds. */
    val seconds: Double,
)

@Serializable data class ConfirmedDto(val added: Int, val stats: TrainingStatsDto)

/** One training example: what's said in [startMs]–[endMs] of the footage at [sourceKey]. */
data class CaptionSample(
    val id: String,
    val sourceKey: String,
    val startMs: Int,
    val endMs: Int,
    val text: String,
    val language: String,
    val origin: String,
)

/**
 * Turns the caption fixes users make in the Editor into training data for speech-to-text.
 *
 * - When a hand-made version is rendered, every caption line the user **corrected** is kept.
 * - "These captions are correct" in the Editor keeps every line of the current version as
 *   **confirmed**.
 *
 * Only accounts whose email is in [collectEmails] are collected (TRAINING_COLLECT_EMAILS), so
 * nobody else's speech is ever kept. The audio isn't copied: a sample is just footage + times +
 * text, and the audio is cut out when the data is exported for training.
 */
class CaptionTrainingService(
    private val collectEmails: Set<String>,
    private val users: UserRepository,
    private val jobs: JobRepository,
    private val projects: ProjectRepository,
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val studio: StudioService,
    private val db: Database,
    private val clock: Clock,
    private val workDir: Path,
    /** Cuts the audio clips (FFmpeg in the real engine). */
    private val processor: VideoProcessor,
) {
    private val log = LoggerFactory.getLogger(CaptionTrainingService::class.java)

    suspend fun enabled(userId: String): Boolean {
        if (collectEmails.isEmpty()) return false
        val email = users.findById(userId)?.email ?: return false
        return email.lowercase() in collectEmails
    }

    /** Keeps the lines corrected in a hand-made version (called when it's rendered). */
    suspend fun recordCorrections(userId: String, base: EditJob, timeline: EditTimeline) {
        val lines = timeline.captionEdits.filter { it.text.isNotBlank() }
        if (lines.isEmpty() || !enabled(userId)) return
        val key = sourceKey(userId, base) ?: return
        save(userId, key, base.options.language, lines, ORIGIN_CORRECTED)
    }

    /** "These captions are correct": keeps every line of the project's current version. Returns how many. */
    suspend fun confirm(userId: String, projectId: String): StudioResult<ConfirmedDto> {
        if (!enabled(userId)) return StudioResult.Invalid("Collecting training data isn't turned on for this account.")
        val base = jobs.currentEdit(projects, userId, projectId) ?: return StudioResult.NotFound
        val timeline = when (val t = studio.timeline(userId, projectId)) {
            is StudioResult.Success -> t.value
            StudioResult.NotFound -> return StudioResult.NotFound
            is StudioResult.Invalid -> return t
            is StudioResult.Job -> return StudioResult.NotFound
        }
        val lines = timeline.captions.filter { it.text.isNotBlank() }
        if (lines.isEmpty()) return StudioResult.Invalid("This version has no captions to confirm.")
        val key = sourceKey(userId, base) ?: return StudioResult.Invalid("The footage of this project is gone.")
        // A line the user corrected stays "corrected".
        val corrected = timeline.timeline.captionEdits.map { it.start to it.end }.toSet()
        val added = save(userId, key, base.options.language, lines.filter { (it.start to it.end) !in corrected }, ORIGIN_CONFIRMED)
        return StudioResult.Success(ConfirmedDto(added, stats(userId)))
    }

    suspend fun stats(userId: String): TrainingStatsDto {
        val list = list(userId)
        return TrainingStatsDto(
            enabled = enabled(userId),
            samples = list.size,
            corrected = list.count { it.origin == ORIGIN_CORRECTED },
            confirmed = list.count { it.origin == ORIGIN_CONFIRMED },
            seconds = list.sumOf { it.endMs - it.startMs } / 1000.0,
        )
    }

    suspend fun clear(userId: String) {
        db.query { CaptionSamplesTable.deleteWhere { CaptionSamplesTable.userId eq userId } }
    }

    suspend fun list(userId: String): List<CaptionSample> = db.query {
        CaptionSamplesTable.selectAll().where { CaptionSamplesTable.userId eq userId }.map {
            CaptionSample(
                it[CaptionSamplesTable.id], it[CaptionSamplesTable.sourceKey], it[CaptionSamplesTable.startMs], it[CaptionSamplesTable.endMs],
                it[CaptionSamplesTable.text], it[CaptionSamplesTable.language], it[CaptionSamplesTable.origin],
            )
        }
    }

    /**
     * Writes a zip of the user's samples: `audio/<id>.wav` (16 kHz mono, what Whisper hears) and
     * `metadata.jsonl` (one line per clip: file_name, text, language, origin, duration). This is
     * the "audiofolder" layout the training kit (and Hugging Face datasets) reads directly.
     */
    suspend fun export(userId: String, out: OutputStream): Int {
        val samples = list(userId)
        Files.createDirectories(workDir)
        val dir = Files.createTempDirectory(workDir, "training")
        try {
            val zip = ZipOutputStream(out)
            val metadata = StringBuilder()
            var written = 0
            for ((key, group) in samples.groupBy { it.sourceKey }) {
                val footage = dir.resolve("footage")
                try {
                    storage.download(key, footage)
                } catch (e: Exception) {
                    log.warn("Training export: footage {} is gone ({}), skipping {} samples", key, e.message, group.size)
                    continue
                }
                for (s in group) {
                    val wav = dir.resolve("${s.id}.wav")
                    // A little extra on each side so the first and last sounds aren't clipped.
                    val start = (s.startMs - PAD_MS).coerceAtLeast(0) / 1000.0
                    val end = (s.endMs + PAD_MS) / 1000.0
                    try {
                        processor.audioClip(footage, start, end, wav)
                    } catch (e: Exception) {
                        log.warn("Training export: couldn't cut {} ({})", s.id, e.message)
                        continue
                    }
                    zip.putNextEntry(ZipEntry("audio/${s.id}.wav"))
                    Files.copy(wav, zip)
                    zip.closeEntry()
                    Files.deleteIfExists(wav)
                    val line = buildJsonObject {
                        put("file_name", "audio/${s.id}.wav")
                        put("text", s.text)
                        put("language", s.language)
                        put("origin", s.origin)
                        put("duration", ((end - start) * 100).roundToInt() / 100.0)
                    }
                    metadata.append(Json.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), line)).append('\n')
                    written++
                }
                Files.deleteIfExists(footage)
            }
            zip.putNextEntry(ZipEntry("metadata.jsonl"))
            zip.write(metadata.toString().toByteArray())
            zip.closeEntry()
            zip.finish()
            zip.flush()
            return written
        } finally {
            dir.toFile().deleteRecursively()
        }
    }

    /** Where the footage of [job] is: the upload, or the joined clips for several. */
    private suspend fun sourceKey(userId: String, job: EditJob): String? =
        if (job.options.extraMediaIds.isEmpty()) media.find(userId, job.mediaId)?.storageKey
        else JobWorker.joinedSourceKey(userId, JobWorker.sourceIdOf(job)).takeIf { storage.sizeOf(it) != null }

    /** Saves [lines]; a sample for the same span replaces the older one. Returns how many were saved. */
    private suspend fun save(userId: String, key: String, language: String, lines: List<CaptionLine>, origin: String): Int {
        val now = clock.instant().atOffset(ZoneOffset.UTC)
        var saved = 0
        for (line in lines) {
            val startMs = (line.start * 1000).roundToInt().coerceAtLeast(0)
            val endMs = (line.end * 1000).roundToInt()
            if (endMs - startMs < MIN_MS || endMs - startMs > MAX_MS) continue // Whisper trains on clips up to 30 s
            db.query {
                CaptionSamplesTable.deleteWhere {
                    (CaptionSamplesTable.userId eq userId) and (CaptionSamplesTable.sourceKey eq key) and
                        (CaptionSamplesTable.startMs eq startMs) and (CaptionSamplesTable.endMs eq endMs)
                }
                CaptionSamplesTable.insert {
                    it[id] = "cap_" + UUID.randomUUID().toString().replace("-", "")
                    it[CaptionSamplesTable.userId] = userId
                    it[sourceKey] = key
                    it[CaptionSamplesTable.startMs] = startMs
                    it[CaptionSamplesTable.endMs] = endMs
                    it[text] = line.text.trim().take(500)
                    it[CaptionSamplesTable.language] = language.take(10)
                    it[CaptionSamplesTable.origin] = origin
                    it[createdAt] = now
                }
            }
            saved++
        }
        return saved
    }

    companion object {
        const val ORIGIN_CORRECTED = "corrected"
        const val ORIGIN_CONFIRMED = "confirmed"
        private const val PAD_MS = 150
        private const val MIN_MS = 300
        private const val MAX_MS = 30_000
    }
}
