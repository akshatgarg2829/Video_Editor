package com.clipforge.server.media

import com.clipforge.server.jobs.currentEdit

import com.clipforge.server.jobs.JobKind
import com.clipforge.server.jobs.JobRepository
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.projects.ProjectRepository
import com.clipforge.server.storage.FileStorage
import kotlinx.serialization.Serializable
import java.time.Clock
import java.time.temporal.ChronoUnit

/**
 * Reply to `GET /api/v1/projects/{id}/playback`: where the app's player can stream the
 * project's video from, until [expiresAt].
 *
 * [url] is absolute (S3) or a path on this server (local storage), like upload links.
 */
@Serializable
data class PlaybackDto(
    val mediaId: String,
    val url: String,
    val contentType: String,
    val durationSeconds: Int,
    /** true: the AI-edited video. false: the original footage (the edit isn't finished yet). */
    val edited: Boolean,
    val expiresAt: String,
    /** The captions are drawn into the picture, so the app shouldn't draw them again. */
    val burnedCaptions: Boolean = false,
)

/** Reply to `GET /api/v1/media/{id}/download`: a link to save the file, with a good file name. */
@Serializable
data class DownloadDto(val url: String, val fileName: String, val sizeBytes: Long, val expiresAt: String)

sealed interface PlaybackResult {
    data class Success(val playback: PlaybackDto) : PlaybackResult
    data object ProjectNotFound : PlaybackResult
    /** The project has no video yet (nothing uploaded for it, e.g. the demo samples). */
    data object NoVideo : PlaybackResult
}

/**
 * Finds which video to show for a project and hands out a short-lived link to it.
 *
 * A project's videos are found through its edit jobs: each job knows the footage it started
 * from (`media_id`) and, once done, the edited result (`output_media_id`). The newest finished
 * edit wins; if there is none yet, the original footage is shown.
 */
class PlaybackService(
    private val projects: ProjectRepository,
    private val jobs: JobRepository,
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val clock: Clock,
    private val linkTtlSeconds: Long,
) {
    suspend fun forProject(userId: String, projectId: String): PlaybackResult {
        projects.find(userId, projectId) ?: return PlaybackResult.ProjectNotFound
        val projectJobs = jobs.listForProject(userId, projectId)

        val edited = jobs.currentEdit(projects, userId, projectId)?.takeIf { it.outputMediaId != null }
        val candidates = listOfNotNull(
            edited?.outputMediaId?.let { it to true },
            projectJobs.firstOrNull()?.mediaId?.let { it to false },
        )
        for ((mediaId, isEdited) in candidates) {
            val file = media.find(userId, mediaId)
            if (file == null || file.status != MediaStatus.Ready) continue
            val expiresAt = clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(linkTtlSeconds)
            return PlaybackResult.Success(
                PlaybackDto(
                    mediaId = file.id,
                    url = storage.presignDownload(file.storageKey, file.contentType, expiresAt),
                    contentType = file.contentType,
                    durationSeconds = file.durationSeconds,
                    edited = isEdited,
                    expiresAt = expiresAt.toString(),
                    burnedCaptions = file.burnedCaptions,
                ),
            )
        }
        return PlaybackResult.NoVideo
    }

    /** A link to download one of the user's files (an edit or an export), or null if it isn't theirs. */
    suspend fun download(userId: String, mediaId: String): DownloadDto? {
        val file = media.find(userId, mediaId)?.takeIf { it.status == MediaStatus.Ready } ?: return null
        val expiresAt = clock.instant().truncatedTo(ChronoUnit.SECONDS).plusSeconds(linkTtlSeconds)
        return DownloadDto(storage.presignDownload(file.storageKey, file.contentType, expiresAt), file.fileName, file.sizeBytes, expiresAt.toString())
    }
}
