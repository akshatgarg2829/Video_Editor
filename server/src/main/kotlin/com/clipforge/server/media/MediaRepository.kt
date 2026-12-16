package com.clipforge.server.media

import com.clipforge.server.db.MediaTable
import com.clipforge.server.db.query
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.ZoneOffset

/** Where media rows are kept. Like projects, every lookup includes the owner's [userId]. */
interface MediaRepository {
    suspend fun create(media: Media): Media
    suspend fun find(userId: String, id: String): Media?

    /** Marks the file as uploaded. Returns false if it doesn't exist for this user. */
    suspend fun markReady(userId: String, id: String, uploadedAt: Instant): Boolean

    /** All of a user's files (for storage totals and deleting the account). */
    suspend fun listForUser(userId: String): List<Media>
}

/** Stores media rows in the `media` table. */
class DatabaseMediaRepository(private val db: Database) : MediaRepository {

    // SQL: INSERT INTO media (...) VALUES (...)
    override suspend fun create(media: Media): Media {
        db.query {
            MediaTable.insert {
                it[id] = media.id
                it[userId] = media.userId
                it[fileName] = media.fileName
                it[contentType] = media.contentType
                it[sizeBytes] = media.sizeBytes
                it[durationSeconds] = media.durationSeconds
                it[storageKey] = media.storageKey
                it[status] = media.status.dbValue
                it[createdAt] = media.createdAt.atOffset(ZoneOffset.UTC)
                it[uploadedAt] = media.uploadedAt?.atOffset(ZoneOffset.UTC)
                it[burnedCaptions] = media.burnedCaptions
            }
        }
        return media
    }

    // SQL: SELECT * FROM media WHERE user_id = ? AND id = ?
    override suspend fun find(userId: String, id: String): Media? = db.query {
        MediaTable.selectAll()
            .where { (MediaTable.userId eq userId) and (MediaTable.id eq id) }
            .map { it.toMedia() }
            .singleOrNull()
    }

    // SQL: UPDATE media SET status = 'ready', uploaded_at = ? WHERE user_id = ? AND id = ?
    override suspend fun markReady(userId: String, id: String, uploadedAt: Instant): Boolean = db.query {
        MediaTable.update({ (MediaTable.userId eq userId) and (MediaTable.id eq id) }) {
            it[status] = MediaStatus.Ready.dbValue
            it[MediaTable.uploadedAt] = uploadedAt.atOffset(ZoneOffset.UTC)
        } == 1
    }

    override suspend fun listForUser(userId: String): List<Media> = db.query {
        MediaTable.selectAll().where { MediaTable.userId eq userId }.map { it.toMedia() }
    }

    private fun ResultRow.toMedia() = Media(
        id = this[MediaTable.id],
        userId = this[MediaTable.userId],
        fileName = this[MediaTable.fileName],
        contentType = this[MediaTable.contentType],
        sizeBytes = this[MediaTable.sizeBytes],
        durationSeconds = this[MediaTable.durationSeconds],
        storageKey = this[MediaTable.storageKey],
        status = MediaStatus.entries.first { it.dbValue == this[MediaTable.status] },
        createdAt = this[MediaTable.createdAt].toInstant(),
        uploadedAt = this[MediaTable.uploadedAt]?.toInstant(),
        burnedCaptions = this[MediaTable.burnedCaptions],
    )
}
