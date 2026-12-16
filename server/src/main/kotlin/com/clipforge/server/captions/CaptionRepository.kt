package com.clipforge.server.captions

import com.clipforge.server.db.CaptionSegmentsTable
import com.clipforge.server.db.CaptionTracksTable
import com.clipforge.server.db.query
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Instant
import java.time.ZoneOffset

/** Stores captions, one track per video. */
interface CaptionRepository {
    /** Saves [transcript] as the captions of video [mediaId], replacing any it had. */
    suspend fun save(userId: String, mediaId: String, transcript: Transcript, now: Instant)

    /** The captions of video [mediaId], or null if it has none (or isn't this user's). */
    suspend fun find(userId: String, mediaId: String): Transcript?
}

class DatabaseCaptionRepository(private val db: Database) : CaptionRepository {

    override suspend fun save(userId: String, mediaId: String, transcript: Transcript, now: Instant) {
        // One transaction: either the whole track is saved, or nothing is.
        db.query {
            // Deleting the track also deletes its lines (ON DELETE CASCADE in migration V7).
            CaptionTracksTable.deleteWhere { CaptionTracksTable.mediaId eq mediaId }
            CaptionTracksTable.insert {
                it[CaptionTracksTable.mediaId] = mediaId
                it[CaptionTracksTable.userId] = userId
                it[language] = transcript.language.take(10)
                it[createdAt] = now.atOffset(ZoneOffset.UTC)
            }
            // batchInsert sends all the lines in one go instead of one INSERT per line.
            CaptionSegmentsTable.batchInsert(transcript.segments.withIndex()) { (index, segment) ->
                this[CaptionSegmentsTable.mediaId] = mediaId
                this[CaptionSegmentsTable.position] = index
                this[CaptionSegmentsTable.startMs] = segment.startMs
                this[CaptionSegmentsTable.endMs] = segment.endMs
                this[CaptionSegmentsTable.text] = segment.text
            }
        }
    }

    override suspend fun find(userId: String, mediaId: String): Transcript? = db.query {
        val track = CaptionTracksTable.selectAll()
            .where { (CaptionTracksTable.mediaId eq mediaId) and (CaptionTracksTable.userId eq userId) }
            .singleOrNull() ?: return@query null
        val segments = CaptionSegmentsTable.selectAll()
            .where { CaptionSegmentsTable.mediaId eq mediaId }
            .orderBy(CaptionSegmentsTable.position, SortOrder.ASC)
            .map { CaptionSegment(it[CaptionSegmentsTable.startMs], it[CaptionSegmentsTable.endMs], it[CaptionSegmentsTable.text]) }
        Transcript(track[CaptionTracksTable.language], segments)
    }
}
