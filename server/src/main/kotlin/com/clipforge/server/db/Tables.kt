package com.clipforge.server.db

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.javatime.timestampWithTimeZone

/**
 * Kotlin description of the `users` table, so we can write queries like
 * `UsersTable.selectAll().where { UsersTable.email eq "a@b.co" }` instead of SQL strings.
 *
 * It must match `V1__create_users.sql`. The SQL file *creates* the table; this object
 * only *describes* it for Exposed.
 */
object UsersTable : Table("users") {
    val id = varchar("id", 40)
    val name = varchar("name", 100)
    val email = varchar("email", 254)
    val passwordHash = varchar("password_hash", 100)
    val createdAt = timestampWithTimeZone("created_at")
    val emailVerified = bool("email_verified").default(false) // added by V9
    val avatarKey = varchar("avatar_key", 200).nullable()
    val plan = varchar("plan", 20).default("free")
    val planExpiresAt = timestampWithTimeZone("plan_expires_at").nullable()
    val googleSub = varchar("google_sub", 64).nullable()
    val settings = varchar("settings", 2000).default("")

    override val primaryKey = PrimaryKey(id)
}

/** Kotlin description of the `refresh_tokens` table (created by `V2__create_refresh_tokens.sql`). */
object RefreshTokensTable : Table("refresh_tokens") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val familyId = varchar("family_id", 40)
    val tokenHash = varchar("token_hash", 64)
    val expiresAt = timestampWithTimeZone("expires_at")
    val createdAt = timestampWithTimeZone("created_at")
    val revokedAt = timestampWithTimeZone("revoked_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

/** Kotlin description of the `projects` table (created by `V3__create_projects.sql`). */
object ProjectsTable : Table("projects") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val title = varchar("title", 120)
    val type = varchar("type", 20)
    val status = varchar("status", 20)
    val aspectRatio = varchar("aspect_ratio", 20)
    val durationSeconds = integer("duration_seconds")
    val sourceDurationSeconds = integer("source_duration_seconds")
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val thumbnailKey = varchar("thumbnail_key", 200).nullable() // added by V6
    val folder = varchar("folder", 60).nullable()                // added by V9
    val currentJobId = varchar("current_job_id", 40).nullable()
    val publishTitle = varchar("publish_title", 200).nullable()
    val publishDescription = varchar("publish_description", 5000).nullable()
    val publishTags = varchar("publish_tags", 500).nullable()

    override val primaryKey = PrimaryKey(id)
}

/** Kotlin description of the `media` table (created by `V4__create_media.sql`). */
object MediaTable : Table("media") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val fileName = varchar("file_name", 255)
    val contentType = varchar("content_type", 100)
    val sizeBytes = long("size_bytes")
    val durationSeconds = integer("duration_seconds")
    val storageKey = varchar("storage_key", 200)
    val status = varchar("status", 20)
    val createdAt = timestampWithTimeZone("created_at")
    val uploadedAt = timestampWithTimeZone("uploaded_at").nullable()
    val burnedCaptions = bool("burned_captions") // added by V8

    override val primaryKey = PrimaryKey(id)
}

/** Kotlin description of the `edit_jobs` table (created by `V5__create_edit_jobs.sql`). */
object EditJobsTable : Table("edit_jobs") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val projectId = varchar("project_id", 40)
    val mediaId = varchar("media_id", 40)
    val aspectRatio = varchar("aspect_ratio", 20)
    val targetSeconds = integer("target_seconds").nullable()
    val removeSilences = bool("remove_silences")
    val captions = bool("captions")
    val brief = varchar("brief", 2000)
    val status = varchar("status", 20)
    val stage = varchar("stage", 30)
    val progress = integer("progress")
    val error = varchar("error", 500).nullable()
    val outputMediaId = varchar("output_media_id", 40).nullable()
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")
    val startedAt = timestampWithTimeZone("started_at").nullable()
    val finishedAt = timestampWithTimeZone("finished_at").nullable()
    val editType = varchar("edit_type", 20)        // added by V8
    val options = varchar("options", 2000)
    val kind = varchar("kind", 20)
    val summary = text("summary").nullable()
    val manual = text("manual").nullable() // added by V9

    override val primaryKey = PrimaryKey(id)
}

/** One captioned video (migration V7). */
object CaptionTracksTable : Table("caption_tracks") {
    val mediaId = varchar("media_id", 40)
    val userId = varchar("user_id", 40)
    val language = varchar("language", 10)
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(mediaId)
}

/** One line of a caption track, with when it starts and ends in the video. */
object CaptionSegmentsTable : Table("caption_segments") {
    val mediaId = varchar("media_id", 40)
    val position = integer("position")
    val startMs = integer("start_ms")
    val endMs = integer("end_ms")
    val text = varchar("text", 500)

    override val primaryKey = PrimaryKey(mediaId, position)
}

/** Added by V8. */
object NotificationsTable : Table("notifications") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val kind = varchar("kind", 30)
    val title = varchar("title", 200)
    val body = varchar("body", 500)
    val projectId = varchar("project_id", 40).nullable()
    val createdAt = timestampWithTimeZone("created_at")
    val readAt = timestampWithTimeZone("read_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

/** Added by V8. */
object PasswordResetsTable : Table("password_resets") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val codeHash = varchar("code_hash", 100)
    val attempts = integer("attempts")
    val expiresAt = timestampWithTimeZone("expires_at")
    val usedAt = timestampWithTimeZone("used_at").nullable()
    val purpose = varchar("purpose", 20).default("reset") // added by V9: "reset" or "verify"
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}

/** Google Play subscriptions (V9). */
object PurchasesTable : Table("purchases") {
    val purchaseToken = varchar("purchase_token", 500)
    val userId = varchar("user_id", 40)
    val productId = varchar("product_id", 100)
    val expiresAt = timestampWithTimeZone("expires_at")
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(purchaseToken)
}

/** Caption lines kept as speech-to-text training examples (V10). */
object CaptionSamplesTable : Table("caption_samples") {
    val id = varchar("id", 40)
    val userId = varchar("user_id", 40)
    val sourceKey = varchar("source_key", 200)
    val startMs = integer("start_ms")
    val endMs = integer("end_ms")
    val text = varchar("text", 500)
    val language = varchar("language", 10)
    val origin = varchar("origin", 20)
    val createdAt = timestampWithTimeZone("created_at")

    override val primaryKey = PrimaryKey(id)
}

/** Phones that get push notifications (Firebase Cloud Messaging tokens). */
object DeviceTokensTable : Table("device_tokens") {
    val token = varchar("token", 512)
    val userId = varchar("user_id", 40)
    val platform = varchar("platform", 16)
    val createdAt = timestampWithTimeZone("created_at")
    val updatedAt = timestampWithTimeZone("updated_at")

    override val primaryKey = PrimaryKey(token)
}
