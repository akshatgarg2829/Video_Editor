package com.clipforge.server.notifications

import com.clipforge.server.db.NotificationsTable
import com.clipforge.server.db.query
import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

/** What kind of news a notification is; the app picks its icon from this. */
@Serializable
enum class NotificationKind(val dbValue: String) {
    @kotlinx.serialization.SerialName("edit_ready") EditReady("edit_ready"),
    @kotlinx.serialization.SerialName("edit_failed") EditFailed("edit_failed"),
    @kotlinx.serialization.SerialName("export_ready") ExportReady("export_ready"),
    @kotlinx.serialization.SerialName("welcome") Welcome("welcome"),
    ;

    companion object {
        fun fromDb(v: String) = entries.firstOrNull { it.dbValue == v } ?: EditReady
    }
}

data class Notification(
    val id: String,
    val userId: String,
    val kind: NotificationKind,
    val title: String,
    val body: String,
    val projectId: String?,
    val createdAt: Instant,
    val readAt: Instant?,
)

@Serializable
data class NotificationDto(
    val id: String,
    val kind: NotificationKind,
    val title: String,
    val body: String,
    val projectId: String? = null,
    val createdAt: String,
    val read: Boolean,
)

@Serializable
data class NotificationListDto(val notifications: List<NotificationDto>, val unread: Int)

fun Notification.toDto() = NotificationDto(id, kind, title, body, projectId, createdAt.toString(), readAt != null)

interface NotificationRepository {
    suspend fun add(userId: String, kind: NotificationKind, title: String, body: String, projectId: String?, now: Instant)
    suspend fun list(userId: String, limit: Int = 50): List<Notification>
    suspend fun markAllRead(userId: String, now: Instant)
}

class DatabaseNotificationRepository(private val db: Database) : NotificationRepository {
    override suspend fun add(userId: String, kind: NotificationKind, title: String, body: String, projectId: String?, now: Instant) {
        db.query {
            NotificationsTable.insert {
                it[id] = "ntf_" + UUID.randomUUID().toString().replace("-", "")
                it[NotificationsTable.userId] = userId
                it[NotificationsTable.kind] = kind.dbValue
                it[NotificationsTable.title] = title.take(200)
                it[NotificationsTable.body] = body.take(500)
                it[NotificationsTable.projectId] = projectId
                it[createdAt] = now.atOffset(ZoneOffset.UTC)
                it[readAt] = null
            }
        }
    }

    override suspend fun list(userId: String, limit: Int): List<Notification> = db.query {
        NotificationsTable.selectAll()
            .where { NotificationsTable.userId eq userId }
            .orderBy(NotificationsTable.createdAt to SortOrder.DESC)
            .limit(limit)
            .map { it.toNotification() }
    }

    override suspend fun markAllRead(userId: String, now: Instant) {
        db.query {
            NotificationsTable.update({ (NotificationsTable.userId eq userId) and NotificationsTable.readAt.isNull() }) {
                it[readAt] = now.atOffset(ZoneOffset.UTC)
            }
        }
    }

    private fun ResultRow.toNotification() = Notification(
        id = this[NotificationsTable.id],
        userId = this[NotificationsTable.userId],
        kind = NotificationKind.fromDb(this[NotificationsTable.kind]),
        title = this[NotificationsTable.title],
        body = this[NotificationsTable.body],
        projectId = this[NotificationsTable.projectId],
        createdAt = this[NotificationsTable.createdAt].toInstant(),
        readAt = this[NotificationsTable.readAt]?.toInstant(),
    )
}
