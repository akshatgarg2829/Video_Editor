package com.clipforge.app.domain.repository

import com.clipforge.app.domain.model.Caption
import com.clipforge.app.domain.model.VideoSource
import com.clipforge.app.domain.model.AppNotification
import com.clipforge.app.domain.model.EditReport
import com.clipforge.app.domain.model.ExportProgress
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
import com.clipforge.app.domain.model.PublishMetadata
import com.clipforge.app.domain.model.Report
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.model.UploadState
import com.clipforge.app.domain.model.SessionCheck
import com.clipforge.app.domain.model.User
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/*
 * Repository contracts. The app only depends on these interfaces; today they are
 * backed by in-memory fakes (data/fake), later by the real API client.
 */

interface AuthRepository {
    val currentUser: StateFlow<User?>
    suspend fun login(email: String, password: String): Result<User>
    /** Creates an account and signs the new user in. */
    suspend fun register(name: String, email: String, password: String): Result<User>
    suspend fun loginWith(provider: AuthProvider): Result<User>
    suspend fun logout()
    /** Asks the server whether the saved login is still valid (called when the app starts). */
    suspend fun checkSession(): SessionCheck
}

interface ProjectRepository {
    fun observeProjects(): Flow<List<Project>>
    suspend fun getProject(id: String): Project?
    suspend fun createProject(title: String, settings: EditSettings, sourceDurationSeconds: Int): Project
    suspend fun updateProject(project: Project)
    /** What the AI did in the project's latest edit, with suggestions; null when it has no finished edit. */
    suspend fun getEditReport(projectId: String): EditReport?

    /** Deletes the project (its videos and edits go with it). */
    suspend fun deleteProject(id: String)
    suspend fun getPublishMetadata(projectId: String): PublishMetadata
}

interface MediaRepository {
    /**
     * Uploads [video] and reports progress. Ends with [UploadState.Done] or [UploadState.Failed]
     * (it never throws). Cancelling the collecting coroutine stops the upload.
     */
    fun upload(video: PickedVideo): Flow<UploadState>
    suspend fun getMedia(id: String): MediaFile?

    /**
     * The video to play for [projectId]: its finished AI edit, or else the original footage.
     * Null when the project has no video (e.g. the sample projects). Throws when the server
     * can't be reached, so the screen can say so.
     */
    suspend fun playbackFor(projectId: String): VideoSource?

    /**
     * The captions of the video file [mediaId], in order. Null when it has none.
     * Throws when the server can't be reached.
     */
    suspend fun captionsFor(mediaId: String): List<Caption>?
}

/**
 * Runs the video upload *outside* any screen, so it keeps going when the user leaves the New
 * Project screen (and on Android, even when the app is closed: see WorkManagerUploadQueue).
 * One upload at a time, like the screen.
 */
interface UploadQueue {
    /** The current or last upload, or null if there is none. Screens show this. */
    val current: StateFlow<UploadState?>

    /** Starts uploading [video], replacing any earlier upload. */
    fun start(video: PickedVideo)

    /** Stops the upload in progress and forgets it. */
    fun cancel()

    /** Forgets a finished upload (it has been used for a project). */
    fun clear()
}

interface EditJobRepository {
    /** Starts an AI edit of the uploaded video [mediaId] for [project] and returns the job id. */
    suspend fun startJob(project: Project, mediaId: String, settings: EditSettings): String

    /** Edits [project] again with a suggestion's [changes] applied, and returns the new job id. */
    suspend fun reEdit(project: Project, changes: Map<String, String>): String

    fun observeJob(jobId: String): Flow<EditJob>
}

interface ExportRepository {
    /**
     * Renders the finished edit at the chosen quality and saves it on the phone. [onProgress]
     * says how far it is. Fails with a message the screen can show.
     */
    suspend fun export(projectId: String, settings: ExportSettings, onProgress: (ExportProgress) -> Unit = {}): Result<ExportResult>
}

interface NotificationRepository {
    /** The latest notifications, newest first. */
    suspend fun list(): List<AppNotification>
    suspend fun markAllRead()
}

/** The account screens and "forgot password". Failures carry a message the screen can show. */
interface AccountRepository {
    suspend fun updateName(name: String): Result<User>
    suspend fun changePassword(current: String, new: String): Result<Unit>
    /** Deletes the account for good; the user is logged out afterwards. */
    suspend fun deleteAccount(password: String): Result<Unit>
    suspend fun requestPasswordReset(email: String): Result<Unit>
    suspend fun resetPassword(email: String, code: String, newPassword: String): Result<Unit>
}

interface ReportRepository {
    suspend fun getReport(period: ReportPeriod): Report
}

interface SettingsRepository {
    val preferences: StateFlow<Preferences>
    suspend fun updatePreferences(transform: (Preferences) -> Preferences)
    suspend fun getPlan(): Plan
}
