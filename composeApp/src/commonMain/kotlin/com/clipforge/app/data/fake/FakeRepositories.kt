package com.clipforge.app.data.fake

import com.clipforge.app.data.sample.SampleData
import com.clipforge.app.domain.model.AppNotification
import com.clipforge.app.domain.model.EditReport
import com.clipforge.app.domain.model.ExportProgress
import com.clipforge.app.domain.model.NotificationKind
import com.clipforge.app.domain.repository.AccountRepository
import com.clipforge.app.domain.repository.NotificationRepository
import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.model.VideoSource
import com.clipforge.app.domain.model.AuthProvider
import com.clipforge.app.domain.model.EditJob
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.ExportResult
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.domain.model.PickedVideo
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.Preferences
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.PublishMetadata
import com.clipforge.app.domain.model.Report
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.repository.ExportRepository
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.domain.repository.SettingsRepository
import com.clipforge.app.domain.usecase.EstimateExportSizeUseCase
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/*
 * In-memory stand-ins for the backend. They simulate network latency with
 * delay() so loading states show up; tests run them on virtual time.
 */

class FakeAuthRepository(private val latencyMs: Long = 700) : AuthRepository {
    private val user = MutableStateFlow<User?>(null)
    override val currentUser: StateFlow<User?> = user.asStateFlow()

    override suspend fun login(email: String, password: String): Result<User> {
        delay(latencyMs)
        if (email.equals(SampleData.WRONG_PASSWORD_EMAIL, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException(Strings.Errors.WRONG_CREDENTIALS))
        }
        val signedIn = SampleData.user.copy(email = email)
        user.value = signedIn
        return Result.success(signedIn)
    }

    override suspend fun register(name: String, email: String, password: String): Result<User> {
        delay(latencyMs)
        if (email.equals(SampleData.user.email, ignoreCase = true)) {
            return Result.failure(IllegalArgumentException(Strings.Errors.EMAIL_TAKEN))
        }
        val signedIn = SampleData.user.copy(name = name, email = email)
        user.value = signedIn
        return Result.success(signedIn)
    }

    override suspend fun loginWith(provider: AuthProvider): Result<User> {
        delay(latencyMs)
        user.value = SampleData.user
        return Result.success(SampleData.user)
    }

    override suspend fun logout() {
        user.value = null
    }

    override suspend fun checkSession(): SessionCheck =
        if (user.value == null) SessionCheck.SignedOut else SessionCheck.Active
}

class InMemoryProjectRepository(
    initial: List<Project> = SampleData.projects,
    private val latencyMs: Long = 300,
) : ProjectRepository {
    private val projects = MutableStateFlow(initial)
    private var nextId = (initial.mapNotNull { it.id.toIntOrNull() }.maxOrNull() ?: 0) + 1

    /** Shorts the edit report lists ("make 10 Shorts"); empty by default. */
    var reportShorts: List<com.clipforge.app.domain.model.ShortClip> = emptyList()

    override fun observeProjects(): Flow<List<Project>> = projects.asStateFlow()

    override suspend fun getProject(id: String): Project? = projects.value.firstOrNull { it.id == id }

    override suspend fun createProject(title: String, settings: EditSettings, sourceDurationSeconds: Int): Project {
        val project = Project(
            id = (nextId++).toString(),
            title = title,
            type = settings.type,
            status = ProjectStatus.Editing,
            durationSeconds = settings.targetLength.seconds?.coerceAtMost(sourceDurationSeconds) ?: sourceDurationSeconds,
            sourceDurationSeconds = sourceDurationSeconds,
            updatedLabel = Strings.Common.JUST_NOW,
            progressPercent = 0,
            aspectRatio = settings.aspectRatio,
            thumbnailIndex = nextId % 6,
        )
        projects.update { listOf(project) + it }
        return project
    }

    override suspend fun updateProject(project: Project) {
        projects.update { list -> list.map { if (it.id == project.id) project else it } }
    }

    override suspend fun getEditReport(projectId: String): EditReport? {
        delay(latencyMs)
        val project = getProject(projectId) ?: return null
        return EditReport(
            title = project.title,
            description = "",
            tags = emptyList(),
            actions = listOf("Cut dead air and filler words."),
            highlights = emptyList(),
            // Each sample suggestion "changes" one option, like the server's do.
            suggestions = SampleData.suggestionsFor(project.type).map { it.copy(changes = it.changes.ifEmpty { mapOf(it.id to "true") }) },
            videoKind = "street",
            shorts = reportShorts,
            seen = listOf(com.clipforge.app.domain.model.SeenThing("car", 9.0), com.clipforge.app.domain.model.SeenThing("person", 6.5)),
        )
    }

    override suspend fun deleteProject(id: String) {
        projects.update { list -> list.filterNot { it.id == id } }
    }

    override suspend fun getPublishMetadata(projectId: String): PublishMetadata {
        delay(latencyMs)
        val project = requireNotNull(getProject(projectId)) { "Unknown project $projectId" }
        return SampleData.metadataFor(project)
    }
}

/** Pretends to upload. Used by tests; the app uses [com.clipforge.app.data.remote.RemoteMediaRepository]. */
class FakeMediaRepository(
    private val chunkBytes: Long = 60_000_000,
    private val chunkDelayMs: Long = 50,
    /** When set, uploads fail with this message after the first chunk. */
    var failWith: String? = null,
) : MediaRepository {
    private val known = mutableMapOf<String, MediaFile>()
    private var nextId = 1

    override fun upload(video: PickedVideo): Flow<UploadState> = flow {
        var sent = 0L
        while (sent < video.sizeBytes) {
            emit(UploadState.InProgress(video, sent))
            delay(chunkDelayMs)
            failWith?.let { emit(UploadState.Failed(video, it)); return@flow }
            sent = (sent + chunkBytes).coerceAtMost(video.sizeBytes)
        }
        val file = MediaFile("med_${nextId++}", video.fileName, video.sizeBytes, video.durationSeconds)
        known[file.id] = file
        emit(UploadState.Done(file))
    }

    override suspend fun getMedia(id: String): MediaFile? = known[id]

    /** Videos to play, by project id. Empty by default: the Editor shows its placeholder. */
    val videos = mutableMapOf<String, VideoSource>()

    override suspend fun playbackFor(projectId: String): VideoSource? = videos[projectId]

    override suspend fun sourceFor(mediaId: String): VideoSource? = VideoSource("fake://$mediaId", 10, edited = true, burnedCaptions = true, mediaId = mediaId)

    /** Captions by media id. Empty by default: no video has captions. */
    val captions = mutableMapOf<String, List<Caption>>()

    override suspend fun captionsFor(mediaId: String): List<Caption>? = captions[mediaId]
}

/**
 * Simulates the server-side AI pipeline. Jobs run in [scope] (the app's scope),
 * so they keep going when the user leaves the Processing screen — like a real
 * backend job — and the project's status and progress stay in sync.
 */
class FakeEditJobRepository(
    private val projects: ProjectRepository,
    private val scope: CoroutineScope,
    private val tickMs: Long = 180,
    private val step: Float = 0.02f,
) : EditJobRepository {
    private val jobs = mutableMapOf<String, MutableStateFlow<EditJob>>()
    private var nextId = 1

    override suspend fun activeJobFor(project: Project): String? =
        jobs.values.map { it.value }.lastOrNull { it.projectId == project.id && !it.isFinished }?.id

    override suspend fun startJob(project: Project, mediaId: String, settings: EditSettings): String {
        val id = "job-${nextId++}"
        val state = MutableStateFlow(EditJob(id, project.id, project.title, settings, project.sourceDurationSeconds, 0f))
        jobs[id] = state
        scope.launch {
            while (!state.value.isComplete) {
                delay(tickMs)
                val job = state.updateAndGet { it.copy(progress = (it.progress + step).coerceAtMost(1f)) }
                projects.getProject(project.id)?.let { current ->
                    projects.updateProject(
                        current.copy(
                            status = if (job.isComplete) ProjectStatus.Ready else ProjectStatus.Editing,
                            progressPercent = (job.progress * 100).toInt(),
                            updatedLabel = Strings.Common.JUST_NOW,
                        ),
                    )
                }
            }
        }
        return id
    }

    /** The changes of each re-edit, for tests. */
    val reEdits = mutableListOf<Pair<String, Map<String, String>>>()

    override suspend fun reEdit(project: Project, changes: Map<String, String>): String {
        reEdits += project.id to changes
        return startJob(project, "media", EditSettings(project.type, "", project.aspectRatio, com.clipforge.app.domain.model.TargetLength.Auto, emptySet()))
    }

    /** Emits progress updates and completes once the job is done. */
    override fun observeJob(jobId: String): Flow<EditJob> {
        val state = jobs[jobId] ?: return flow { error("Unknown job $jobId") }
        return state.transformWhile { job ->
            emit(job)
            !job.isComplete
        }
    }
}

class FakeExportRepository(
    private val projects: ProjectRepository,
    private val latencyMs: Long = 1200,
    private val estimateSize: EstimateExportSizeUseCase = EstimateExportSizeUseCase(),
) : ExportRepository {
    /** Media ids saved with [saveVideo], in order. */
    val saved = mutableListOf<String>()

    override suspend fun saveVideo(mediaId: String, onProgress: (Float) -> Unit): Result<String> {
        delay(latencyMs / 4)
        onProgress(1f)
        saved += mediaId
        return Result.success("content://fake/$mediaId")
    }

    override suspend fun export(projectId: String, settings: ExportSettings, onProgress: (ExportProgress) -> Unit): Result<ExportResult> {
        onProgress(ExportProgress.Rendering(0.5f))
        delay(latencyMs)
        onProgress(ExportProgress.Saving(1f))
        val project = projects.getProject(projectId)
            ?: return Result.failure(IllegalStateException(Strings.Errors.PROJECT_GONE))
        projects.updateProject(project.copy(status = ProjectStatus.Ready, updatedLabel = Strings.Common.JUST_NOW))
        return Result.success(
            ExportResult(
                projectId = projectId,
                quality = settings.quality,
                sizeGigabytes = estimateSize(project.durationSeconds, settings.quality, settings.frameRate),
                publishedTo = settings.destinations,
            ),
        )
    }
}

class FakeReportRepository(private val latencyMs: Long = 250) : ReportRepository {
    override suspend fun getReport(period: ReportPeriod): Report {
        delay(latencyMs)
        return SampleData.report(period)
    }
}

class InMemorySettingsRepository(
    initial: Preferences = Preferences(),
    private val plan: Plan = SampleData.plan,
) : SettingsRepository {
    private val prefs = MutableStateFlow(initial)
    override val preferences: StateFlow<Preferences> = prefs.asStateFlow()

    override suspend fun updatePreferences(transform: (Preferences) -> Preferences) {
        prefs.update(transform)
    }

    override suspend fun getPlan(): Plan = plan
}

/** Notifications for tests and previews. */
class FakeNotificationRepository(
    var items: List<AppNotification> = listOf(
        AppNotification("n1", NotificationKind.EditReady, "Your edit is ready: Minecraft Hardcore", "Cut 12:40 (40%).", "1", "10 min ago", read = false),
        AppNotification("n2", NotificationKind.ExportReady, "Export ready: Podcast ep. 12", "1080p, 30 fps, 4m 12s.", "3", "Yesterday", read = true),
    ),
) : NotificationRepository {
    override suspend fun list(): List<AppNotification> = items
    override suspend fun markAllRead() {
        items = items.map { it.copy(read = true) }
    }
}

/** Account changes for tests: [password] is the current password. */
class FakeAccountRepository(
    private val auth: FakeAuthRepository? = null,
    var password: String = "password1",
) : AccountRepository {
    var resetCode = "123456"
    var deleted = false

    override suspend fun updateName(name: String): Result<User> =
        Result.success(User("u1", name.trim(), "demo@clipforge.ai"))

    override suspend fun changePassword(current: String, new: String): Result<Unit> = when {
        current != password -> Result.failure(IllegalArgumentException(Strings.Errors.WRONG_PASSWORD))
        new.length < 8 -> Result.failure(IllegalArgumentException(Strings.Login.errorPasswordTooShort(8)))
        else -> Result.success(Unit).also { password = new }
    }

    override suspend fun deleteAccount(password: String): Result<Unit> =
        if (password != this.password) Result.failure(IllegalArgumentException(Strings.Errors.WRONG_PASSWORD))
        else Result.success(Unit).also { deleted = true; auth?.logout() }

    override suspend fun requestPasswordReset(email: String): Result<Unit> = Result.success(Unit)

    override suspend fun resetPassword(email: String, code: String, newPassword: String): Result<Unit> =
        if (code != resetCode) Result.failure(IllegalArgumentException(Strings.Account.CODE_WRONG))
        else Result.success(Unit).also { password = newPassword }
}

/** A live view that moves along with each call (tests and previews). */
class FakeLiveRepository(private val views: List<com.clipforge.app.domain.model.LiveView>) : com.clipforge.app.domain.repository.LiveRepository {
    private var next = 0
    val frameRequests = mutableListOf<Int>()

    override suspend fun live(jobId: String): com.clipforge.app.domain.model.LiveView? =
        views.getOrNull(next)?.also { if (next < views.size - 1) next++ } ?: views.lastOrNull()

    override suspend fun frame(jobId: String): ByteArray? {
        frameRequests += next
        return byteArrayOf(1, 2, 3)
    }

    override suspend fun browserLink(jobId: String): String? = "http://localhost:8080/live/$jobId?t=abc"
}
