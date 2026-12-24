package com.clipforge.server.jobs

import com.clipforge.server.db.EditJobsTable
import com.clipforge.server.db.query
import com.clipforge.server.engine.EditSummary
import com.clipforge.server.engine.EditTimeline
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.ZoneOffset

/** Reads and writes edit jobs. User-facing reads always filter by owner. */
interface JobRepository {
    suspend fun create(job: EditJob): EditJob
    suspend fun find(userId: String, id: String): EditJob?

    /**
     * Takes the oldest queued job and marks it running, or returns null if there is none.
     * "Claiming" is one UPDATE that only succeeds while the job is still queued, so two workers
     * can never run the same job.
     */
    suspend fun claimNext(now: Instant): EditJob?

    /** The jobs of one project, newest first. */
    suspend fun listForProject(userId: String, projectId: String): List<EditJob>

    suspend fun updateProgress(id: String, stage: JobStage, progress: Int, now: Instant)
    suspend fun markDone(id: String, outputMediaId: String, now: Instant, summary: EditSummary? = null)

    /** The newest finished edit (not export) of a project, or null. */
    suspend fun latestDone(userId: String, projectId: String): EditJob?

    /** Every job of a user created after [since], for reports. */
    suspend fun listForUser(userId: String, since: Instant): List<EditJob>
    suspend fun markFailed(id: String, error: String, now: Instant)

    /** After a restart: jobs left "running" were interrupted, so they go back in the queue. Returns how many. */
    suspend fun requeueRunning(now: Instant): Int

    /** Queued or running → cancelled. False if it had already finished. */
    suspend fun markCancelled(id: String, now: Instant): Boolean

    /** How many of [userId]'s jobs are queued or running now. */
    suspend fun activeCount(userId: String): Int
}

class DatabaseJobRepository(private val db: Database) : JobRepository {

    override suspend fun create(job: EditJob): EditJob {
        db.query {
            EditJobsTable.insert {
                it[id] = job.id
                it[userId] = job.userId
                it[projectId] = job.projectId
                it[mediaId] = job.mediaId
                it[aspectRatio] = job.aspectRatio.dbValue
                it[targetSeconds] = job.targetSeconds
                it[removeSilences] = job.removeSilences
                it[captions] = job.captions
                it[brief] = job.brief
                it[status] = job.status.dbValue
                it[stage] = job.stage.dbValue
                it[progress] = job.progress
                it[error] = job.error
                it[outputMediaId] = job.outputMediaId
                it[editType] = job.type.dbValue
                it[options] = job.options.encode()
                it[kind] = job.kind.dbValue
                it[manual] = job.manual?.let { m -> summaryJson.encodeToString(EditTimeline.serializer(), m) }
                it[createdAt] = job.createdAt.atOffset(ZoneOffset.UTC)
                it[updatedAt] = job.updatedAt.atOffset(ZoneOffset.UTC)
            }
        }
        return job
    }

    override suspend fun find(userId: String, id: String): EditJob? = db.query {
        EditJobsTable.selectAll()
            .where { (EditJobsTable.userId eq userId) and (EditJobsTable.id eq id) }
            .singleOrNull()
            ?.toJob()
    }

    override suspend fun listForProject(userId: String, projectId: String): List<EditJob> = db.query {
        EditJobsTable.selectAll()
            .where { (EditJobsTable.userId eq userId) and (EditJobsTable.projectId eq projectId) }
            .orderBy(EditJobsTable.createdAt to SortOrder.DESC)
            .limit(20)
            .map { it.toJob() }
    }

    override suspend fun claimNext(now: Instant): EditJob? = db.query {
        val next = EditJobsTable.selectAll()
            .where { EditJobsTable.status eq JobStatus.Queued.dbValue }
            .orderBy(EditJobsTable.createdAt to SortOrder.ASC)
            .limit(1)
            .singleOrNull()
            ?: return@query null
        val id = next[EditJobsTable.id]
        val claimed = EditJobsTable.update({ (EditJobsTable.id eq id) and (EditJobsTable.status eq JobStatus.Queued.dbValue) }) {
            it[status] = JobStatus.Running.dbValue
            it[startedAt] = now.atOffset(ZoneOffset.UTC)
            it[updatedAt] = now.atOffset(ZoneOffset.UTC)
        } == 1
        if (claimed) next.toJob().copy(status = JobStatus.Running) else null
    }

    override suspend fun updateProgress(id: String, stage: JobStage, progress: Int, now: Instant) {
        db.query {
            EditJobsTable.update({ EditJobsTable.id eq id }) {
                it[EditJobsTable.stage] = stage.dbValue
                it[EditJobsTable.progress] = progress.coerceIn(0, 100)
                it[updatedAt] = now.atOffset(ZoneOffset.UTC)
            }
        }
    }

    override suspend fun latestDone(userId: String, projectId: String): EditJob? = db.query {
        EditJobsTable.selectAll()
            .where {
                (EditJobsTable.userId eq userId) and (EditJobsTable.projectId eq projectId) and
                    (EditJobsTable.status eq JobStatus.Done.dbValue) and (EditJobsTable.kind eq JobKind.Edit.dbValue)
            }
            .orderBy(EditJobsTable.createdAt to SortOrder.DESC)
            .limit(1)
            .map { it.toJob() }
            .firstOrNull()
    }

    override suspend fun listForUser(userId: String, since: Instant): List<EditJob> = db.query {
        EditJobsTable.selectAll()
            .where { (EditJobsTable.userId eq userId) and (EditJobsTable.createdAt greaterEq since.atOffset(ZoneOffset.UTC)) }
            .orderBy(EditJobsTable.createdAt to SortOrder.ASC)
            .map { it.toJob() }
    }

    override suspend fun markDone(id: String, outputMediaId: String, now: Instant, summary: EditSummary?) {
        db.query {
            EditJobsTable.update({ EditJobsTable.id eq id }) {
                it[status] = JobStatus.Done.dbValue
                it[stage] = JobStage.Done.dbValue
                it[progress] = 100
                it[EditJobsTable.outputMediaId] = outputMediaId
                if (summary != null) it[EditJobsTable.summary] = summaryJson.encodeToString(EditSummary.serializer(), summary)
                it[updatedAt] = now.atOffset(ZoneOffset.UTC)
                it[finishedAt] = now.atOffset(ZoneOffset.UTC)
            }
        }
    }

    override suspend fun markFailed(id: String, error: String, now: Instant) {
        db.query {
            EditJobsTable.update({ EditJobsTable.id eq id }) {
                it[status] = JobStatus.Failed.dbValue
                it[EditJobsTable.error] = error.take(500)
                it[updatedAt] = now.atOffset(ZoneOffset.UTC)
                it[finishedAt] = now.atOffset(ZoneOffset.UTC)
            }
        }
    }

    override suspend fun markCancelled(id: String, now: Instant): Boolean = db.query {
        EditJobsTable.update({ (EditJobsTable.id eq id) and (EditJobsTable.status inList listOf(JobStatus.Queued.dbValue, JobStatus.Running.dbValue)) }) {
            // Stored as "failed" with this exact message (the table only allows the four original statuses).
            it[status] = JobStatus.Failed.dbValue
            it[error] = CANCELLED_MESSAGE
            it[updatedAt] = now.atOffset(ZoneOffset.UTC)
            it[finishedAt] = now.atOffset(ZoneOffset.UTC)
        } == 1
    }

    override suspend fun activeCount(userId: String): Int = db.query {
        EditJobsTable.selectAll()
            .where { (EditJobsTable.userId eq userId) and (EditJobsTable.status inList listOf(JobStatus.Queued.dbValue, JobStatus.Running.dbValue)) }
            .count().toInt()
    }

    override suspend fun requeueRunning(now: Instant): Int = db.query {
        EditJobsTable.update({ EditJobsTable.status eq JobStatus.Running.dbValue }) {
            it[status] = JobStatus.Queued.dbValue
            it[stage] = JobStage.Queued.dbValue
            it[progress] = 0
            it[updatedAt] = now.atOffset(ZoneOffset.UTC)
        }
    }

    private fun ResultRow.toJob() = EditJob(
        id = this[EditJobsTable.id],
        userId = this[EditJobsTable.userId],
        projectId = this[EditJobsTable.projectId],
        mediaId = this[EditJobsTable.mediaId],
        aspectRatio = AspectRatio.entries.first { it.dbValue == this[EditJobsTable.aspectRatio] },
        targetSeconds = this[EditJobsTable.targetSeconds],
        removeSilences = this[EditJobsTable.removeSilences],
        captions = this[EditJobsTable.captions],
        brief = this[EditJobsTable.brief],
        status = JobStatus.entries.first { it.dbValue == this[EditJobsTable.status] }
            .let { if (it == JobStatus.Failed && this[EditJobsTable.error] == CANCELLED_MESSAGE) JobStatus.Cancelled else it },
        stage = JobStage.fromDb(this[EditJobsTable.stage]),
        progress = this[EditJobsTable.progress],
        error = this[EditJobsTable.error],
        outputMediaId = this[EditJobsTable.outputMediaId],
        createdAt = this[EditJobsTable.createdAt].toInstant(),
        updatedAt = this[EditJobsTable.updatedAt].toInstant(),
        type = ProjectType.entries.firstOrNull { it.dbValue == this[EditJobsTable.editType] } ?: ProjectType.YouTube,
        options = JobOptions.decode(this[EditJobsTable.options]),
        kind = JobKind.fromDb(this[EditJobsTable.kind]),
        summary = this[EditJobsTable.summary]?.let { runCatching { summaryJson.decodeFromString(EditSummary.serializer(), it) }.getOrNull() },
        startedAt = this[EditJobsTable.startedAt]?.toInstant(),
        finishedAt = this[EditJobsTable.finishedAt]?.toInstant(),
        manual = this[EditJobsTable.manual]?.let { runCatching { summaryJson.decodeFromString(EditTimeline.serializer(), it) }.getOrNull() },
    )

    private val summaryJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    companion object {
        const val CANCELLED_MESSAGE = "Cancelled."
    }
}
