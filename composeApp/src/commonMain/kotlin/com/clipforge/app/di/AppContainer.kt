package com.clipforge.app.di

import com.clipforge.app.data.remote.AccountApi
import com.clipforge.app.data.remote.EngineApi
import com.clipforge.app.data.remote.GallerySaver
import com.clipforge.app.data.remote.RemoteAccountRepository
import com.clipforge.app.data.remote.RemoteExportRepository
import com.clipforge.app.data.remote.RemoteNotificationRepository
import com.clipforge.app.data.remote.RemoteReportRepository
import com.clipforge.app.data.remote.RemoteSettingsRepository
import com.clipforge.app.domain.repository.AccountRepository
import com.clipforge.app.domain.repository.NotificationRepository
import com.clipforge.app.strings.Strings
import com.clipforge.app.data.remote.ImageLoader
import com.clipforge.app.data.remote.AuthApi
import com.clipforge.app.data.remote.HttpClientFactory
import com.clipforge.app.data.remote.JobsApi
import com.clipforge.app.data.remote.RemoteEditJobRepository
import com.clipforge.app.data.remote.MediaApi
import com.clipforge.app.data.remote.RemoteMediaRepository
import com.clipforge.app.data.remote.VideoFileReader
import com.clipforge.app.data.remote.ProjectsApi
import com.clipforge.app.data.remote.RemoteAuthRepository
import com.clipforge.app.data.remote.RemoteProjectRepository
import com.clipforge.app.data.remote.TokenRefresher
import com.clipforge.app.data.remote.SessionStore
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.repository.ExportRepository
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.domain.repository.SettingsRepository
import com.clipforge.app.data.upload.InAppUploadQueue
import com.clipforge.app.domain.repository.UploadQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import io.ktor.client.HttpClient

/**
 * Manual dependency injection: one place that decides which implementation
 * backs each repository.
 *
 * Every repository talks to the real API (`server/` module) at [apiBaseUrl]. The fakes in
 * `data/fake` are only used by tests and previews.
 *
 * Created once per app process (Android: [com.clipforge.app.ClipforgeApplication], iOS: MainViewController).
 */
class AppContainer(
    /** Address of the Clipforge API, see [com.clipforge.app.data.remote.ApiConfig]. */
    val apiBaseUrl: String,
    /** Where the login is saved on this device (encrypted; each platform provides its own). */
    val sessionStore: SessionStore,
    /** Reads picked videos for uploading (each platform provides its own). */
    val videoFileReader: VideoFileReader,
    /** Lives as long as the app; used for work that outlives a screen. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
    /** Builds the platform's upload queue; null = [InAppUploadQueue] (uploads stop when the app closes). */
    private val uploadQueueFactory: ((AppContainer) -> UploadQueue)? = null,
    /** Saves exported videos to the phone's gallery; the default says saving isn't available here. */
    val gallerySaver: GallerySaver = GallerySaver { _, _, _, _ -> error(Strings.Errors.EXPORT_NOT_ON_THIS_PHONE) },
    /** This phone's push token (Android: Firebase); the default has none, so push is off. */
    private val pushTokenSource: com.clipforge.app.platform.PushTokenSource = com.clipforge.app.platform.PushTokenSource.None,
) {
    // Networking: every request carries the saved token, if there is one.
    val httpClient: HttpClient by lazy {
        HttpClientFactory.create(apiBaseUrl, accessToken = { sessionStore.load()?.accessToken })
    }

    /** Renews the 1-hour access token with the 30-day refresh token when the server says 401. */
    val tokenRefresher: TokenRefresher by lazy { TokenRefresher(httpClient, sessionStore) }
    private val remoteAuth: RemoteAuthRepository by lazy {
        RemoteAuthRepository(AuthApi(httpClient, tokenRefresher), sessionStore, appScope, beforeLogout = { pushRegistration.unregister() })
    }
    val authRepository: AuthRepository get() = remoteAuth

    /** Tells the server which phones to send "your edit is ready" to; [start] it once at app start. */
    val pushRegistration: com.clipforge.app.data.push.PushRegistration by lazy {
        com.clipforge.app.data.push.PushRegistration(
            com.clipforge.app.data.remote.DevicesApi(httpClient, tokenRefresher), pushTokenSource, remoteAuth.currentUser, appScope,
            newTokens = com.clipforge.app.platform.PushEvents.newTokens,
        )
    }

    /** The AI edit's summary and suggestions, re-edits, exports and downloads. */
    private val engineApi: EngineApi by lazy { EngineApi(httpClient, tokenRefresher, apiBaseUrl) }
    private val accountApi: AccountApi by lazy { AccountApi(httpClient, tokenRefresher) }

    val projectRepository: ProjectRepository by lazy {
        RemoteProjectRepository(ProjectsApi(httpClient, tokenRefresher), currentUserId = { authRepository.currentUser.value?.id }, engine = engineApi)
    }
    val mediaRepository: MediaRepository by lazy {
        RemoteMediaRepository(MediaApi(httpClient, tokenRefresher, apiBaseUrl), videoFileReader, engineApi)
    }
    /** Watching an edit while the server works on it. */
    val liveRepository: com.clipforge.app.domain.repository.LiveRepository by lazy {
        com.clipforge.app.data.remote.RemoteLiveRepository(JobsApi(httpClient, tokenRefresher), apiBaseUrl)
    }
    val editJobRepository: EditJobRepository by lazy {
        RemoteEditJobRepository(JobsApi(httpClient, tokenRefresher), projectRepository, appScope, engine = engineApi)
    }
    /** Runs uploads outside the screens. Android passes its WorkManager version (survives closing the app). */
    val uploadQueue: UploadQueue by lazy { uploadQueueFactory?.invoke(this) ?: InAppUploadQueue(mediaRepository, appScope) }

    /** Downloads and caches thumbnails (see ui/components/RemoteImage.kt). */
    val imageLoader: ImageLoader by lazy { ImageLoader(httpClient, apiBaseUrl) }
    val exportRepository: ExportRepository by lazy {
        RemoteExportRepository(engineApi, JobsApi(httpClient, tokenRefresher), httpClient, gallerySaver)
    }
    val reportRepository: ReportRepository by lazy { RemoteReportRepository(accountApi) }
    val settingsRepository: SettingsRepository by lazy { RemoteSettingsRepository(accountApi) }
    @OptIn(kotlin.time.ExperimentalTime::class)
    val notificationRepository: NotificationRepository by lazy {
        RemoteNotificationRepository(accountApi, now = { kotlin.time.Clock.System.now().toEpochMilliseconds() })
    }
    val accountRepository: AccountRepository by lazy { RemoteAccountRepository(accountApi, remoteAuth) }

    /** The hand editor, versions, and project tools (copy, delete several, other formats, covers). */
    val studioRepository: com.clipforge.app.domain.repository.StudioRepository by lazy {
        com.clipforge.app.data.remote.RemoteStudioRepository(
            com.clipforge.app.data.remote.StudioApi(httpClient, tokenRefresher, apiBaseUrl),
            projectRepository as RemoteProjectRepository,
            editJobRepository,
        )
    }

    /** Profile photo, plan, settings, email confirmation, Google and Play features. */
    val profileRepository: com.clipforge.app.domain.repository.ProfileRepository by lazy {
        com.clipforge.app.data.remote.RemoteProfileRepository(com.clipforge.app.data.remote.ProfileApi(httpClient, tokenRefresher, apiBaseUrl))
    }

    /** Downloads a file's bytes (a cover picture to save). */
    suspend fun downloadBytes(url: String): ByteArray = imageLoader.load(url) ?: error(Strings.Errors.SERVER_UNREACHABLE)
}
