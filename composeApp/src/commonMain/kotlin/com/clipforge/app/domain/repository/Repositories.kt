package com.clipforge.app.domain.repository

import com.clipforge.app.domain.model.*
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

    /** Signs in with a Google ID token from the phone's Google sign-in sheet. */
    suspend fun loginWithGoogle(idToken: String): Result<User> = Result.failure(UnsupportedOperationException("Google sign-in isn't available."))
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

    /** A video file to play by its id (one of several Shorts); null when it can't be played here. */
    suspend fun sourceFor(mediaId: String): VideoSource? = null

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

    /** Follows a job started elsewhere (a hand-made edit, another format), so [observeJob] works for it. */
    fun follow(jobId: String, project: Project) {}

    /**
     * The edit of [project] running now (started here or elsewhere), followed so its progress can
     * be shown; null when nothing is running (it may have just finished).
     */
    suspend fun activeJobFor(project: Project): String? = null
}

interface ExportRepository {
    /**
     * Renders the finished edit at the chosen quality and saves it on the phone. [onProgress]
     * says how far it is. Fails with a message the screen can show.
     */
    suspend fun export(projectId: String, settings: ExportSettings, onProgress: (ExportProgress) -> Unit = {}): Result<ExportResult>

    /**
     * Saves a finished video file (one of several Shorts) to the phone's gallery as it is, and
     * returns its address on the phone (for sharing). [onProgress] goes 0…1.
     */
    suspend fun saveVideo(mediaId: String, onProgress: (Float) -> Unit = {}): Result<String> =
        Result.failure(UnsupportedOperationException(com.clipforge.app.strings.Strings.Errors.EXPORT_NOT_ON_THIS_PHONE))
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

/**
 * The Editor's timeline and hand-made edits, versions, and project tools (duplicate, delete
 * several, other formats, cover pictures). Failures throw with a message the screen can show.
 */
interface StudioRepository {
    suspend fun timeline(projectId: String): StudioTimeline
    /** Renders a hand-made edit; returns the job id to follow on the Processing screen. */
    suspend fun renderManual(projectId: String, timeline: EditTimeline): String
    suspend fun versions(projectId: String): List<EditVersion>
    suspend fun restoreVersion(projectId: String, versionId: String)
    suspend fun duplicate(projectId: String): Project
    /** Returns how many were deleted. */
    suspend fun deleteMany(ids: List<String>): Int
    /** Edits the same footage for [type] (e.g. a vertical Short) as a new project; returns the job id. */
    suspend fun makeVariant(projectId: String, type: EditType): String
    suspend fun cover(projectId: String, atSeconds: Double, text: String, look: String): CoverPicture
    suspend fun estimate(mediaIds: List<String>, captions: Boolean): EditEstimate
    suspend fun cancelJob(jobId: String)
    /** Changes only what's given (null keeps it). [folder] "" takes the project out of its folder. */
    suspend fun updateDetails(
        projectId: String,
        title: String? = null,
        folder: String? = null,
        publishTitle: String? = null,
        publishDescription: String? = null,
        publishTags: List<String>? = null,
    ): Project
    /** Re-reads the project list from the server (pull to refresh). Throws when offline. */
    suspend fun refreshProjects()

    /** "These captions are correct": keeps every caption line of the current version as training data. */
    suspend fun confirmCaptions(projectId: String): TrainingStats = throw UnsupportedOperationException()
}

/** What this server offers: Google sign-in (with the client id to ask Google for) and purchases. */
data class ServerFeatures(val googleClientId: String?, val billingEnabled: Boolean, val productIds: List<String>)

/** The signed-in user's profile: photo, plan, storage, settings, email verification and Pro. */
interface ProfileRepository {
    /** The last loaded profile (null until [refresh] has worked once). */
    val profile: StateFlow<Profile?>
    suspend fun refresh(): Profile
    suspend fun updateSettings(transform: (AccountSettings) -> AccountSettings): AccountSettings
    suspend fun uploadAvatar(image: PickedImage): Profile
    suspend fun removeAvatar(): Profile
    suspend fun sendVerification()
    suspend fun verifyEmail(code: String)
    suspend fun features(): ServerFeatures
    /** After a Google Play purchase: the server checks it with Google and makes the account Pro. */
    suspend fun verifyPurchase(productId: String, purchaseToken: String): Profile

    /** Caption training data kept so far (only for accounts collecting it). */
    suspend fun trainingStats(): TrainingStats? = null
}

/** Watching an edit while the server works on it. */
interface LiveRepository {
    /** What the server is doing with [jobId] now; null when there's no live view (finished long ago). */
    suspend fun live(jobId: String): com.clipforge.app.domain.model.LiveView?

    /** The latest picture the server looked at (a small JPEG); null when there isn't one yet. */
    suspend fun frame(jobId: String): ByteArray?

    /** A link to watch the same thing in a browser on the computer running the server, valid 2 hours. */
    suspend fun browserLink(jobId: String): String?
}
