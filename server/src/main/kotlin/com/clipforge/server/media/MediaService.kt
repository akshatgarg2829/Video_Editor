package com.clipforge.server.media

import com.clipforge.server.storage.FileStorage
import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

/** What can come out of starting an upload. */
sealed interface CreateUploadResult {
    data class Success(val response: CreateUploadResponse) : CreateUploadResult
    data class InvalidInput(val fieldErrors: Map<String, String>) : CreateUploadResult
}

/** What can come out of confirming an upload. */
sealed interface CompleteUploadResult {
    data class Success(val media: MediaDto) : CompleteUploadResult
    data object NotFound : CompleteUploadResult

    /** The file isn't in storage yet, or not all of it arrived. Maps to HTTP 409. */
    data object FileMissing : CompleteUploadResult
}

/**
 * The upload rules. An upload takes three steps:
 *
 * 1. [createUpload]: the app says what it's about to send. The server checks it, creates a
 *    `pending` media row, and returns a short-lived upload link.
 * 2. The app sends the file to that link (straight to storage, not through this class).
 * 3. [complete]: the app says it's done. The server checks the file really is in storage,
 *    with the right size, and marks the media `ready`.
 *
 * Step 3 matters: the app can't simply be trusted to say "done", so the server looks for itself.
 */
class MediaService(
    private val media: MediaRepository,
    private val storage: FileStorage,
    private val clock: Clock,
    private val maxUploadBytes: Long,
    private val uploadLinkTtlSeconds: Long,
    private val newMediaId: () -> String = { "med_" + UUID.randomUUID().toString().replace("-", "") },
) {

    suspend fun createUpload(userId: String, request: CreateUploadRequest): CreateUploadResult {
        val fileName = request.fileName.trim()
        val contentType = request.contentType.trim().lowercase()
        val errors = buildMap {
            when {
                fileName.isEmpty() -> put("fileName", "File name is required.")
                fileName.length > MAX_FILE_NAME_LENGTH -> put("fileName", "File name must be $MAX_FILE_NAME_LENGTH characters or fewer.")
            }
            if (!CONTENT_TYPE.matches(contentType)) put("contentType", "Only video files can be uploaded.")
            when {
                request.sizeBytes <= 0 -> put("sizeBytes", "The file is empty.")
                request.sizeBytes > maxUploadBytes -> put("sizeBytes", "The file is too big. The limit is ${maxUploadBytes / MEGABYTE} MB.")
            }
            if (request.durationSeconds !in 0..MAX_DURATION_SECONDS) {
                put("durationSeconds", "Must be between 0 and $MAX_DURATION_SECONDS seconds.")
            }
        }
        if (errors.isNotEmpty()) return CreateUploadResult.InvalidInput(errors)

        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        val id = newMediaId()
        val created = media.create(
            Media(
                id = id,
                userId = userId,
                fileName = fileName,
                contentType = contentType,
                sizeBytes = request.sizeBytes,
                durationSeconds = request.durationSeconds,
                // Grouped by user, so one user's files are easy to find (or delete) together.
                storageKey = "media/$userId/$id",
                status = MediaStatus.Pending,
                createdAt = now,
                uploadedAt = null,
            ),
        )
        val expiresAt = now.plusSeconds(uploadLinkTtlSeconds)
        val link = storage.presignUpload(created.storageKey, contentType, created.sizeBytes, expiresAt)
        return CreateUploadResult.Success(
            CreateUploadResponse(
                media = created.toDto(),
                upload = UploadTicketDto(link.url, link.method, link.headers, expiresAt.toString()),
            ),
        )
    }

    suspend fun complete(userId: String, mediaId: String): CompleteUploadResult {
        val current = media.find(userId, mediaId) ?: return CompleteUploadResult.NotFound
        if (current.status == MediaStatus.Ready) return CompleteUploadResult.Success(current.toDto()) // asked twice: fine

        val storedSize = storage.sizeOf(current.storageKey)
        if (storedSize != current.sizeBytes) return CompleteUploadResult.FileMissing

        val uploadedAt = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        if (!media.markReady(userId, mediaId, uploadedAt)) return CompleteUploadResult.NotFound
        return CompleteUploadResult.Success(current.copy(status = MediaStatus.Ready, uploadedAt = uploadedAt).toDto())
    }

    suspend fun get(userId: String, mediaId: String): MediaDto? = media.find(userId, mediaId)?.toDto()

    companion object {
        const val MAX_FILE_NAME_LENGTH = 255           // matches media.file_name VARCHAR(255)
        const val MAX_DURATION_SECONDS = 12 * 3600
        const val MEGABYTE = 1024L * 1024
        /** "video/" plus a subtype like mp4, quicktime, x-matroska. */
        private val CONTENT_TYPE = Regex("^video/[a-z0-9.+-]+$")
    }
}
