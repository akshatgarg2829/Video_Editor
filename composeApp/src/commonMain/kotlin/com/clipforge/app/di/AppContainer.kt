package com.clipforge.app.di

import com.clipforge.app.data.fake.FakeExportRepository
import com.clipforge.app.data.fake.FakeReportRepository
import com.clipforge.app.data.fake.InMemorySettingsRepository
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
 * Login now goes to the real API (`server/` module) at [apiBaseUrl]; the other
 * repositories are still fakes until their endpoints exist.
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
) {
    // Networking: every request carries the saved token, if there is one.
    val httpClient: HttpClient by lazy {
        HttpClientFactory.create(apiBaseUrl, accessToken = { sessionStore.load()?.accessToken })
    }

    /** Renews the 1-hour access token with the 30-day refresh token when the server says 401. */
    val tokenRefresher: TokenRefresher by lazy { TokenRefresher(httpClient, sessionStore) }
    val authRepository: AuthRepository by lazy {
        RemoteAuthRepository(AuthApi(httpClient, tokenRefresher), sessionStore, appScope)
    }
    val projectRepository: ProjectRepository by lazy {
        RemoteProjectRepository(ProjectsApi(httpClient, tokenRefresher), currentUserId = { authRepository.currentUser.value?.id })
    }
    val mediaRepository: MediaRepository by lazy {
        RemoteMediaRepository(MediaApi(httpClient, tokenRefresher, apiBaseUrl), videoFileReader)
    }
    val editJobRepository: EditJobRepository by lazy {
        RemoteEditJobRepository(JobsApi(httpClient, tokenRefresher), projectRepository, appScope)
    }
    /** Runs uploads outside the screens. Android passes its WorkManager version (survives closing the app). */
    val uploadQueue: UploadQueue by lazy { uploadQueueFactory?.invoke(this) ?: InAppUploadQueue(mediaRepository, appScope) }

    /** Downloads and caches thumbnails (see ui/components/RemoteImage.kt). */
    val imageLoader: ImageLoader by lazy { ImageLoader(httpClient, apiBaseUrl) }
    val exportRepository: ExportRepository by lazy { FakeExportRepository(projectRepository) }
    val reportRepository: ReportRepository by lazy { FakeReportRepository() }
    val settingsRepository: SettingsRepository by lazy { InMemorySettingsRepository() }
}
