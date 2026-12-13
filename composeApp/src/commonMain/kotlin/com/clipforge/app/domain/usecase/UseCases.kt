package com.clipforge.app.domain.usecase

import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ExportResult
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.MediaFile
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.AuthRepository
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.repository.ExportRepository
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.util.titleFromFileName
import kotlin.math.ceil

// ----------------------------------------------------------------- Login

enum class CredentialError { EmailBlank, EmailInvalid, PasswordBlank, PasswordTooShort }

data class CredentialErrors(val email: CredentialError? = null, val password: CredentialError? = null) {
    val isValid: Boolean get() = email == null && password == null
}

class ValidateCredentialsUseCase {
    operator fun invoke(email: String, password: String): CredentialErrors = CredentialErrors(
        email = when {
            email.isBlank() -> CredentialError.EmailBlank
            !EMAIL.matches(email.trim()) -> CredentialError.EmailInvalid
            else -> null
        },
        password = when {
            password.isEmpty() -> CredentialError.PasswordBlank
            password.length < MIN_PASSWORD_LENGTH -> CredentialError.PasswordTooShort
            else -> null
        },
    )

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
        private val EMAIL = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}

sealed interface LoginResult {
    data class Success(val user: User) : LoginResult
    data class Invalid(val errors: CredentialErrors) : LoginResult
    data class Failure(val message: String) : LoginResult
}

class LoginUseCase(
    private val auth: AuthRepository,
    private val validate: ValidateCredentialsUseCase = ValidateCredentialsUseCase(),
) {
    suspend operator fun invoke(email: String, password: String): LoginResult {
        val errors = validate(email, password)
        if (!errors.isValid) return LoginResult.Invalid(errors)
        return auth.login(email.trim(), password).fold(
            onSuccess = { LoginResult.Success(it) },
            onFailure = { LoginResult.Failure(it.message ?: "Couldn't log in. Try again.") },
        )
    }
}

// ----------------------------------------------------------------- Projects

/** Filter = null means "All". */
class FilterProjectsUseCase {
    operator fun invoke(projects: List<Project>, type: EditType?, query: String): List<Project> {
        val q = query.trim()
        return projects
            .filter { type == null || it.type == type }
            .filter { q.isEmpty() || it.title.contains(q, ignoreCase = true) }
    }
}

// ----------------------------------------------------------------- AI edit

/** Default brief and output settings for each kind of video. */
class DefaultEditSettingsUseCase {
    operator fun invoke(type: EditType): EditSettings = EditSettings(
        type = type,
        brief = when (type) {
            EditType.Gaming -> "Make a 10-minute highlight video. Keep all the clutch fights, cut the looting and menus, add hype music and big captions."
            EditType.Shorts -> "Find the 5 most engaging moments and turn each into a 45-second vertical Short with captions."
            EditType.YouTube -> "Tighten the pacing, remove mistakes, add chapters and B-roll where I mention products."
            EditType.Podcast -> "Remove filler words and long pauses, keep the camera on whoever is speaking."
        },
        aspectRatio = if (type == EditType.Shorts) AspectRatio.Portrait else AspectRatio.Landscape,
        targetLength = if (type == EditType.Shorts) TargetLength.OneMinute else TargetLength.TenMinutes,
        tools = AiTool.defaults,
    )
}

/** Rough render time shown before the user starts the job. */
class EstimateRenderMinutesUseCase {
    operator fun invoke(settings: EditSettings, sourceDurationSeconds: Int): Int {
        val sourceMinutes = sourceDurationSeconds / 60.0
        val perTool = 0.35 * settings.tools.size
        val lengthFactor = when (settings.targetLength) {
            TargetLength.OneMinute -> 0.6
            TargetLength.TenMinutes -> 1.0
            TargetLength.Auto -> 1.0
            TargetLength.Full -> 1.4
        }
        val minutes = (1.5 + sourceMinutes * 0.04 + perTool) * lengthFactor
        return ceil(minutes).toInt().coerceAtLeast(1)
    }
}

enum class EditSettingsError { BriefTooShort, NoTools }

sealed interface StartEditResult {
    data class Started(val jobId: String, val projectId: String) : StartEditResult
    data class Invalid(val error: EditSettingsError) : StartEditResult
}

class StartAiEditUseCase(
    private val projects: ProjectRepository,
    private val jobs: EditJobRepository,
) {
    suspend operator fun invoke(media: MediaFile, settings: EditSettings): StartEditResult {
        validate(settings)?.let { return StartEditResult.Invalid(it) }
        val project = projects.createProject(
            title = titleFromFileName(media.fileName),
            settings = settings,
            sourceDurationSeconds = media.durationSeconds,
        )
        val jobId = jobs.startJob(project, settings)
        return StartEditResult.Started(jobId, project.id)
    }

    fun validate(settings: EditSettings): EditSettingsError? = when {
        settings.brief.trim().length < MIN_BRIEF_LENGTH -> EditSettingsError.BriefTooShort
        settings.tools.isEmpty() -> EditSettingsError.NoTools
        else -> null
    }

    companion object {
        const val MIN_BRIEF_LENGTH = 10
    }
}

// ----------------------------------------------------------------- Export

class EstimateExportSizeUseCase {
    /** Size in GB of an export with these settings. */
    operator fun invoke(durationSeconds: Int, quality: VideoQuality, frameRate: FrameRate): Double =
        quality.gigabytesPerTenMinutes * (durationSeconds / 600.0) * frameRate.sizeMultiplier
}

sealed interface ExportOutcome {
    data class Success(val result: ExportResult) : ExportOutcome
    data object NoDestination : ExportOutcome
    data class Failure(val message: String) : ExportOutcome
}

class ExportAndPublishUseCase(private val exports: ExportRepository) {
    suspend operator fun invoke(projectId: String, settings: ExportSettings): ExportOutcome {
        if (settings.destinations.isEmpty()) return ExportOutcome.NoDestination
        return exports.export(projectId, settings).fold(
            onSuccess = { ExportOutcome.Success(it) },
            onFailure = { ExportOutcome.Failure(it.message ?: "Export failed. Try again.") },
        )
    }
}

/** Platforms (not "save to device") the video was published to. */
fun ExportResult.platformCount(): Int = publishedTo.count { it.isPlatform }

fun Set<Destination>.platformCount(): Int = count { it.isPlatform }
