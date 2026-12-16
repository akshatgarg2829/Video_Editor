package com.clipforge.server.projects

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

// ---------------------------------------------------------------------------
// Values a project can have. @SerialName sets the exact text in the JSON and in the
// database ("youtube", not "YouTube"). Anything else in a request is rejected with 400.
// ---------------------------------------------------------------------------

@Serializable
enum class ProjectType(val dbValue: String) {
    @SerialName("youtube") YouTube("youtube"),
    @SerialName("shorts") Shorts("shorts"),
    @SerialName("gaming") Gaming("gaming"),
    @SerialName("podcast") Podcast("podcast"),
}

@Serializable
enum class ProjectStatus(val dbValue: String) {
    /** Created, no AI edit yet. */
    @SerialName("draft") Draft("draft"),

    /** The AI edit is running. */
    @SerialName("editing") Editing("editing"),

    /** Edited and ready to export. */
    @SerialName("ready") Ready("ready"),
}

@Serializable
enum class AspectRatio(val dbValue: String) {
    @SerialName("landscape") Landscape("landscape"),
    @SerialName("portrait") Portrait("portrait"),
    @SerialName("square") Square("square"),
}

/** How the server stores a project. */
data class Project(
    val id: String,
    val userId: String,
    val title: String,
    val type: ProjectType,
    val status: ProjectStatus,
    val aspectRatio: AspectRatio,
    val durationSeconds: Int,
    val sourceDurationSeconds: Int,
    val createdAt: Instant,
    val updatedAt: Instant,
    /** Where the project's thumbnail JPEG is in file storage; null until one is made. */
    val thumbnailKey: String? = null,
    /** The folder it's filed in on the Projects screen; null for none. */
    val folder: String? = null,
    /** The edit version shown, played and exported; null means the newest. */
    val currentJobId: String? = null,
    val publishTitle: String? = null,
    val publishDescription: String? = null,
    /** Tags to post with, comma-separated. */
    val publishTags: String? = null,
)

// ---------------------------------------------------------------------------
// DTOs: the JSON the app sends and receives.
// ---------------------------------------------------------------------------

/** Body of `POST /api/v1/projects`. Fields with a default may be left out. */
@Serializable
data class CreateProjectRequest(
    val title: String,
    val type: ProjectType,
    val sourceDurationSeconds: Int,
    /** Length of the edited video; defaults to the full footage. */
    val durationSeconds: Int? = null,
    val aspectRatio: AspectRatio = AspectRatio.Landscape,
    val status: ProjectStatus = ProjectStatus.Draft,
)

/**
 * Body of `PATCH /api/v1/projects/{id}`. PATCH means "change only what I send":
 * a field that is left out (null) keeps its current value.
 */
@Serializable
data class UpdateProjectRequest(
    val title: String? = null,
    val status: ProjectStatus? = null,
    val durationSeconds: Int? = null,
    /** A folder name; "" takes it out of its folder. */
    val folder: String? = null,
    val publishTitle: String? = null,
    val publishDescription: String? = null,
    val publishTags: List<String>? = null,
)

/** One project as the app sees it. Times are ISO-8601 text, e.g. "2026-12-15T13:30:00Z". */
@Serializable
data class ProjectDto(
    val id: String,
    val title: String,
    val type: ProjectType,
    val status: ProjectStatus,
    val aspectRatio: AspectRatio,
    val durationSeconds: Int,
    val sourceDurationSeconds: Int,
    val createdAt: String,
    val updatedAt: String,
    /** A link to a small JPEG of the video (works for at least an hour), or null if there's none yet. */
    val thumbnailUrl: String? = null,
    val folder: String? = null,
    /** What to post with: set by the user on the Export screen, else null (the AI's summary is used). */
    val publishTitle: String? = null,
    val publishDescription: String? = null,
    val publishTags: List<String>? = null,
)

/**
 * Reply to `GET /api/v1/projects`. Wrapped in an object rather than a bare list, so fields
 * like paging ("nextCursor") can be added later without breaking older apps.
 */
@Serializable
data class ProjectListResponse(
    val projects: List<ProjectDto>,
)

fun Project.toDto(thumbnailUrl: String? = null) = ProjectDto(
    id = id,
    title = title,
    type = type,
    status = status,
    aspectRatio = aspectRatio,
    durationSeconds = durationSeconds,
    sourceDurationSeconds = sourceDurationSeconds,
    createdAt = createdAt.toString(),
    updatedAt = updatedAt.toString(),
    thumbnailUrl = thumbnailUrl,
    folder = folder,
    publishTitle = publishTitle,
    publishDescription = publishDescription,
    publishTags = publishTags?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() },
)
