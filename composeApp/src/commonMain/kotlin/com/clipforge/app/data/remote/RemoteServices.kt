package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AppNotification
import com.clipforge.app.domain.model.ChartPoint
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ExportProgress
import com.clipforge.app.domain.model.ExportResult
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.Kpi
import com.clipforge.app.domain.model.NotificationKind
import com.clipforge.app.domain.model.Plan
import com.clipforge.app.domain.model.Preferences
import com.clipforge.app.domain.model.Report
import com.clipforge.app.domain.model.ReportPeriod
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.AccountRepository
import com.clipforge.app.domain.repository.ExportRepository
import com.clipforge.app.domain.repository.NotificationRepository
import com.clipforge.app.domain.repository.ReportRepository
import com.clipforge.app.domain.repository.SettingsRepository
import com.clipforge.app.strings.Strings
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeoutConfig
import io.ktor.client.plugins.timeout
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

val VideoQuality.apiValue: String get() = when (this) {
    VideoQuality.HD -> "hd"
    VideoQuality.FullHD -> "fullhd"
    VideoQuality.UltraHD -> "uhd"
}

val FrameRate.fps: Int get() = when (this) {
    FrameRate.Fps30 -> 30
    FrameRate.Fps60 -> 60
}

/**
 * Exporting: the server renders the finished edit again at the chosen quality and frame rate
 * (an "export" job, followed like an edit), then the app downloads it straight into the
 * phone's gallery. Sharing to YouTube or Instagram happens on the Export screen afterwards.
 */
class RemoteExportRepository(
    private val engine: EngineApi,
    private val jobs: JobsApi,
    private val client: HttpClient,
    private val saver: GallerySaver,
    private val pollMillis: Long = 1_000,
) : ExportRepository {

    override suspend fun saveVideo(mediaId: String, onProgress: (Float) -> Unit): Result<String> = try {
        Result.success(downloadToGallery(engine.download(mediaId), onProgress))
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(IllegalStateException(e.message ?: Strings.Errors.EXPORT_FAILED, e))
    }

    /** Streams a finished video from its signed link into the phone's gallery; returns its address. */
    private suspend fun downloadToGallery(link: DownloadDto, onProgress: (Float) -> Unit): String =
        client.prepareGet(link.url) {
            attributes.put(SkipAuth, true) // the signed link is the permission
            timeout {
                requestTimeoutMillis = HttpTimeoutConfig.INFINITE_TIMEOUT_MS
                socketTimeoutMillis = 60_000
            }
        }.execute { response ->
            if (!response.status.isSuccess()) throw ApiException.Http(response.status.value, null, Strings.Errors.EXPORT_FAILED)
            saver.saveVideo(link.fileName, link.sizeBytes, response.bodyAsChannel()) { written ->
                onProgress(if (link.sizeBytes > 0) written.toFloat() / link.sizeBytes else 0f)
            }
        }

    override suspend fun export(projectId: String, settings: ExportSettings, onProgress: (ExportProgress) -> Unit): Result<ExportResult> = try {
        onProgress(ExportProgress.Rendering(0f))
        var job = engine.export(projectId, ExportRequestDto(settings.quality.apiValue, settings.frameRate.fps))
        while (job.status != "done" && job.status != "failed") {
            delay(pollMillis)
            job = try {
                jobs.get(job.id)
            } catch (e: ApiException.Network) {
                continue // no connection for a moment: ask again
            }
            onProgress(ExportProgress.Rendering(job.progress / 100f))
        }
        if (job.status == "failed") throw ApiException.Http(500, null, job.error ?: Strings.Errors.EXPORT_FAILED)

        val link = engine.download(job.outputMediaId!!)
        onProgress(ExportProgress.Saving(0f))
        val uri = downloadToGallery(link) { onProgress(ExportProgress.Saving(it)) }
        Result.success(
            ExportResult(
                projectId = projectId,
                quality = settings.quality,
                sizeGigabytes = link.sizeBytes / 1_000_000_000.0,
                publishedTo = settings.destinations,
                savedUri = uri,
                fileName = link.fileName,
            ),
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.failure(e)
    } catch (e: Exception) {
        Result.failure(IllegalStateException(e.message ?: Strings.Errors.EXPORT_FAILED, e))
    }
}

class RemoteNotificationRepository(
    private val api: AccountApi,
    /** The current time in milliseconds, for "10 min ago". */
    private val now: () -> Long,
) : NotificationRepository {
    override suspend fun list(): List<AppNotification> = api.notifications().notifications.map { n ->
        AppNotification(
            id = n.id,
            kind = when (n.kind) {
                "edit_failed" -> NotificationKind.EditFailed
                "export_ready" -> NotificationKind.ExportReady
                "welcome" -> NotificationKind.Welcome
                else -> NotificationKind.EditReady
            },
            title = n.title,
            body = n.body,
            projectId = n.projectId,
            timeLabel = agoLabel(n.createdAt, now()),
            read = n.read,
        )
    }

    override suspend fun markAllRead() = api.markNotificationsRead()
}

/** Account changes, and "forgot password". Keeps the signed-in user in step with the server. */
class RemoteAccountRepository(
    private val api: AccountApi,
    private val auth: RemoteAuthRepository,
) : AccountRepository {
    override suspend fun updateName(name: String): Result<User> = attempt {
        api.updateName(name.trim()).toDomain().also { auth.userChanged(it) }
    }

    override suspend fun changePassword(current: String, new: String): Result<Unit> = attempt { api.changePassword(current, new) }

    override suspend fun deleteAccount(password: String): Result<Unit> = attempt {
        api.deleteAccount(password)
        auth.accountDeleted()
    }

    override suspend fun requestPasswordReset(email: String): Result<Unit> = attempt { api.forgotPassword(email.trim()) }

    override suspend fun resetPassword(email: String, code: String, newPassword: String): Result<Unit> =
        attempt { api.resetPassword(email.trim(), code.trim(), newPassword) }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Result.failure(e)
    }
}

class RemoteReportRepository(private val api: AccountApi) : ReportRepository {
    override suspend fun getReport(period: ReportPeriod): Report {
        val dto = api.report(
            when (period) {
                ReportPeriod.Week -> "week"
                ReportPeriod.Month -> "month"
                ReportPeriod.Year -> "year"
            },
        )
        return Report(
            period = period,
            chartTitle = dto.chartTitle,
            chart = dto.chart.map { ChartPoint(it.label, it.value) },
            kpis = dto.kpis.map { Kpi(it.label, it.value, it.note) },
            editsByType = dto.editsByType.mapNotNull { t -> editTypeFromApi(t.type)?.let { it to t.count } },
            storageUsedGb = dto.storageUsedGb,
            storageTotalGb = dto.storageTotalGb,
        )
    }
}

/** Preferences live on the phone; the plan and its usage come from the server. */
class RemoteSettingsRepository(
    private val api: AccountApi,
    initial: Preferences = Preferences(),
) : SettingsRepository {
    private val prefs = MutableStateFlow(initial)
    override val preferences: StateFlow<Preferences> = prefs.asStateFlow()

    override suspend fun updatePreferences(transform: (Preferences) -> Preferences) = prefs.update(transform)

    override suspend fun getPlan(): Plan = try {
        val usage = api.usage()
        Plan(usage.plan, usage.minutesUsed, usage.minutesTotal, usage.renews)
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiException) {
        Plan(Strings.Plans.FREE, 0, 120, "")
    }
}

private fun editTypeFromApi(value: String): EditType? = EditType.entries.firstOrNull { it.apiValue == value }
