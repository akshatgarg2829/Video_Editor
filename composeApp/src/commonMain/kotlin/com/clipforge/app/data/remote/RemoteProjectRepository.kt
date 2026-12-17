package com.clipforge.app.data.remote

import com.clipforge.app.data.sample.SampleData
import com.clipforge.app.domain.model.EditReport
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.PublishMetadata
import com.clipforge.app.domain.repository.ProjectRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * The real [ProjectRepository]: projects live on the server, with a copy kept in memory.
 *
 * - **Show fast, then refresh:** a screen gets the copy straight away, while a fresh list is
 *   fetched in the background ("stale-while-revalidate").
 * - **One user's projects only:** the copy remembers whose it is, so after logging in as
 *   someone else the old list is never shown.
 * - **Progress stays on the phone:** the AI-edit progress (0–100) changes several times a second
 *   and isn't stored on the server yet, so only real changes (title, status, length) are sent.
 */
class RemoteProjectRepository(
    private val api: ProjectsApi,
    private val currentUserId: () -> String?,
    /** The AI edit's summary and suggestions; null in tests that don't need them. */
    private val engine: EngineApi? = null,
    /** The current time in milliseconds since 1970. Tests pass a fixed time. */
    @OptIn(ExperimentalTime::class)
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : ProjectRepository {

    private data class Cache(val ownerId: String?, val projects: List<Project>)

    private val cache = MutableStateFlow<Cache?>(null)

    /** Progress of AI edits started on this phone, by project id. */
    private val progress = mutableMapOf<String, Int>()

    override fun observeProjects(): Flow<List<Project>> = channelFlow {
        val owner = currentUserId()
        if (cache.value?.ownerId != owner) cache.value = null // never show another user's list
        launch { refresh(owner) }
        cache.collectLatest { current ->
            if (current != null && current.ownerId == owner) send(current.projects)
        }
    }

    /** Loads the list from the server. If that fails, the screen keeps the copy it has. */
    private suspend fun refresh(owner: String?) {
        try {
            val fresh = api.list().map { it.toDomain(now(), progress[it.id] ?: 0) }
            cache.value = Cache(owner, fresh)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            println("ClipforgeApi: couldn't load projects: ${e.message}")
            // Nothing to show yet: show an empty list rather than loading forever.
            if (cache.value == null) cache.value = Cache(owner, emptyList())
        }
    }

    override suspend fun getProject(id: String): Project? {
        cached(id)?.let { return it }
        return try {
            api.get(id).toDomain(now(), progress[id] ?: 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            null
        }
    }

    /** Creates the project on the server. Throws [ApiException] if that fails (the caller shows the message). */
    override suspend fun createProject(title: String, settings: EditSettings, sourceDurationSeconds: Int): Project {
        val dto = api.create(
            CreateProjectRequestDto(
                title = title,
                type = settings.type.apiValue,
                sourceDurationSeconds = sourceDurationSeconds,
                durationSeconds = settings.targetLength.seconds?.coerceAtMost(sourceDurationSeconds)
                    ?: sourceDurationSeconds,
                aspectRatio = settings.aspectRatio.apiValue,
                // The AI edit starts right after creating it.
                status = ProjectStatus.Editing.apiValue,
            ),
        )
        progress[dto.id] = 0
        val project = dto.toDomain(now())
        val owner = currentUserId()
        cache.update { current ->
            val others = current?.takeIf { it.ownerId == owner }?.projects.orEmpty()
            Cache(owner, listOf(project) + others)
        }
        return project
    }

    override suspend fun updateProject(project: Project) {
        val before = cached(project.id)
        progress[project.id] = project.progressPercent
        replaceInCache(project) // the screen updates straight away

        // Send only what the server stores, and only if it changed.
        val change = UpdateProjectRequestDto(
            title = project.title.takeIf { it != before?.title },
            status = project.status.apiValue.takeIf { project.status != before?.status },
            durationSeconds = project.durationSeconds.takeIf { it != before?.durationSeconds },
        )
        if (change == UpdateProjectRequestDto()) return
        try {
            val saved = api.update(project.id, change).toDomain(now(), project.progressPercent)
            replaceInCache(saved)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // Keep the change on the phone; the next refresh shows what the server has.
            println("ClipforgeApi: couldn't save project ${project.id}: ${e.message}")
        }
    }

    // Suggestions and publish text come from the AI pipeline, which isn't built yet.
    override suspend fun getEditReport(projectId: String): EditReport? {
        val api = engine ?: return null
        return try {
            api.edit(projectId).toDomain()
        } catch (e: ApiException.Http) {
            // 404: no finished edit yet (a draft, or a sample project).
            if (e.status == 404) null else throw e
        }
    }

    /** The AI's title and tags when there's an edit; otherwise a title from the project. */
    override suspend fun getPublishMetadata(projectId: String): PublishMetadata {
        val project = requireNotNull(getProject(projectId)) { "Unknown project $projectId" }
        val report = runCatching { getEditReport(projectId) }.getOrNull()
        return if (report != null && report.title.isNotBlank()) {
            PublishMetadata(title = report.title, tags = report.tags.map { "#" + it.replace(" ", "") }, thumbnailOptions = 3)
        } else {
            SampleData.metadataFor(project)
        }
    }

    override suspend fun deleteProject(id: String) {
        api.delete(id)
        progress.remove(id)
        cache.update { current -> current?.copy(projects = current.projects.filterNot { it.id == id }) }
    }

    /** Pull to refresh: re-reads the list, and throws when the server can't be reached. */
    suspend fun reload() {
        val owner = currentUserId()
        val fresh = api.list().map { it.toDomain(now(), progress[it.id] ?: 0) }
        cache.value = Cache(owner, fresh)
    }

    /** A project made elsewhere (a copy, another format) or changed by the server: show it now. */
    fun putInCache(project: Project) {
        cache.update { current ->
            val list = current?.projects.orEmpty()
            val replaced = if (list.any { it.id == project.id }) list.map { if (it.id == project.id) project else it } else listOf(project) + list
            Cache(current?.ownerId ?: currentUserId(), replaced)
        }
    }

    fun removeFromCache(ids: Collection<String>) {
        ids.forEach { progress.remove(it) }
        cache.update { current -> current?.copy(projects = current.projects.filterNot { it.id in ids }) }
    }

    /** Sends a change straight to the server (no copy kept on failure) and returns the saved project. */
    suspend fun updateRemote(id: String, change: UpdateProjectRequestDto): Project = fromServer(api.update(id, change))

    /** The server's project → the app's, keeping this phone's edit progress. */
    fun fromServer(dto: ProjectDto): Project = dto.toDomain(now(), progress[dto.id] ?: 0)

    private fun cached(id: String): Project? = cache.value?.projects?.firstOrNull { it.id == id }

    private fun replaceInCache(project: Project) {
        cache.update { current ->
            current?.copy(projects = current.projects.map { if (it.id == project.id) project else it })
        }
    }
}
