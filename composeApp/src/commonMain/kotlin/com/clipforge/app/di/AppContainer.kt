package com.clipforge.app.di

import com.clipforge.app.data.fake.FakeAuthRepository
import com.clipforge.app.data.fake.FakeEditJobRepository
import com.clipforge.app.data.fake.FakeExportRepository
import com.clipforge.app.data.fake.FakeMediaRepository
import com.clipforge.app.data.fake.FakeReportRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.data.fake.InMemorySettingsRepository
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.repository.ExportRepository
import com.clipforge.app.domain.repository.MediaRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency injection: one place that decides which implementation
 * backs each repository. Swap the fakes for API-backed classes when the
 * backend is ready — nothing else in the app has to change.
 *
 * Created once per app process (Android: [com.clipforge.app.ClipforgeApplication], iOS: MainViewController).
 */
class AppContainer(
    /** Lives as long as the app; used for work that outlives a screen. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
) {
    val authRepository: AuthRepository by lazy { FakeAuthRepository() }
    val projectRepository: ProjectRepository by lazy { InMemoryProjectRepository() }
    val mediaRepository: MediaRepository by lazy { FakeMediaRepository() }
    val editJobRepository: EditJobRepository by lazy { FakeEditJobRepository(projectRepository, appScope) }
    val exportRepository: ExportRepository by lazy { FakeExportRepository(projectRepository) }
    val reportRepository: ReportRepository by lazy { FakeReportRepository() }
    val settingsRepository: SettingsRepository by lazy { InMemorySettingsRepository() }
}
