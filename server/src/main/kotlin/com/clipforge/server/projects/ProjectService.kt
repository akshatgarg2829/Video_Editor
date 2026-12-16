package com.clipforge.server.projects

import java.time.Clock
import java.time.temporal.ChronoUnit
import java.util.UUID

/** Everything that can come out of creating or changing a project. */
sealed interface ProjectResult {
    data class Success(val project: ProjectDto) : ProjectResult

    /** Invalid fields. Maps to HTTP 400. */
    data class InvalidInput(val fieldErrors: Map<String, String>) : ProjectResult

    /** No such project for this user. Maps to HTTP 404. */
    data object NotFound : ProjectResult
}

/**
 * The project rules. Like AuthService it knows nothing about HTTP. The user id always comes
 * from the access token (never from the request body), so nobody can act as someone else.
 */
class ProjectService(
    private val projects: ProjectRepository,
    private val clock: Clock,
    /** Turns a thumbnail's storage key into a link the app can load. No storage in tests: no links. */
    private val thumbnailLink: (key: String) -> String? = { null },
    private val newProjectId: () -> String = { "prj_" + UUID.randomUUID().toString().replace("-", "") },
) {

    suspend fun list(userId: String): List<ProjectDto> = projects.listForUser(userId).map { it.dto() }

    suspend fun get(userId: String, id: String): ProjectDto? = projects.find(userId, id)?.dto()

    private fun Project.dto() = toDto(thumbnailUrl = thumbnailKey?.let(thumbnailLink))

    suspend fun create(userId: String, request: CreateProjectRequest): ProjectResult {
        val title = request.title.trim()
        val duration = request.durationSeconds ?: request.sourceDurationSeconds
        val errors = buildMap {
            validateTitle(title)?.let { put("title", it) }
            validateSeconds(request.sourceDurationSeconds)?.let { put("sourceDurationSeconds", it) }
            validateSeconds(duration)?.let { put("durationSeconds", it) }
        }
        if (errors.isNotEmpty()) return ProjectResult.InvalidInput(errors)

        val now = now()
        val project = projects.create(
            Project(
                id = newProjectId(),
                userId = userId,
                title = title,
                type = request.type,
                status = request.status,
                aspectRatio = request.aspectRatio,
                durationSeconds = duration,
                sourceDurationSeconds = request.sourceDurationSeconds,
                createdAt = now,
                updatedAt = now,
            ),
        )
        return ProjectResult.Success(project.dto())
    }

    suspend fun update(userId: String, id: String, request: UpdateProjectRequest): ProjectResult {
        val title = request.title?.trim()
        val errors = buildMap {
            title?.let { validateTitle(it) }?.let { put("title", it) }
            request.durationSeconds?.let { validateSeconds(it) }?.let { put("durationSeconds", it) }
        }
        if (errors.isNotEmpty()) return ProjectResult.InvalidInput(errors)

        request.folder?.let { if (it.trim().length > 60) return ProjectResult.InvalidInput(mapOf("folder" to "Folder names are at most 60 characters.")) }
        request.publishTitle?.let { if (it.length > 200) return ProjectResult.InvalidInput(mapOf("publishTitle" to "Keep the title under 100 characters for YouTube.")) }
        request.publishDescription?.let { if (it.length > 5000) return ProjectResult.InvalidInput(mapOf("publishDescription" to "Keep the description under 5000 characters.")) }
        val tags = request.publishTags?.map { it.trim().removePrefix("#") }?.filter { it.isNotEmpty() }?.distinct()?.joinToString(",")
        if (tags != null && tags.length > 500) return ProjectResult.InvalidInput(mapOf("publishTags" to "Use fewer tags (500 characters at most)."))

        val current = projects.find(userId, id) ?: return ProjectResult.NotFound
        val changed = current.copy(
            title = title ?: current.title,
            status = request.status ?: current.status,
            durationSeconds = request.durationSeconds ?: current.durationSeconds,
            folder = request.folder?.trim()?.let { it.ifEmpty { null } } ?: current.folder,
            publishTitle = request.publishTitle?.trim() ?: current.publishTitle,
            publishDescription = request.publishDescription ?: current.publishDescription,
            publishTags = tags ?: current.publishTags,
            updatedAt = now(),
        )
        if (!projects.update(changed)) return ProjectResult.NotFound // deleted in the meantime
        return ProjectResult.Success(changed.dto())
    }

    suspend fun delete(userId: String, id: String): Boolean = projects.delete(userId, id)

    // Whole milliseconds, so a time survives the trip through JSON and the database unchanged.
    private fun now() = clock.instant().truncatedTo(ChronoUnit.MILLIS)

    private fun validateTitle(title: String): String? = when {
        title.isEmpty() -> "Title is required."
        title.length > MAX_TITLE_LENGTH -> "Title must be $MAX_TITLE_LENGTH characters or fewer."
        else -> null
    }

    private fun validateSeconds(seconds: Int): String? =
        if (seconds in 0..MAX_DURATION_SECONDS) null else "Must be between 0 and $MAX_DURATION_SECONDS seconds."

    companion object {
        const val MAX_TITLE_LENGTH = 120          // matches projects.title VARCHAR(120)
        const val MAX_DURATION_SECONDS = 12 * 3600 // 12 hours of footage
    }
}
