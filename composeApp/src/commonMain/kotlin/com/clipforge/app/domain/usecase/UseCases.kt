package com.clipforge.app.domain.usecase

import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.MontageType
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ExportProgress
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
import com.clipforge.app.strings.Strings
import kotlinx.coroutines.CancellationException
import kotlin.math.ceil

// ----------------------------------------------------------------- Login

enum class CredentialError { NameBlank, NameTooLong, EmailBlank, EmailInvalid, PasswordBlank, PasswordTooShort }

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
            onFailure = { LoginResult.Failure(it.message ?: Strings.Errors.LOGIN_FAILED) },
        )
    }
}

// ---------------------------------------------------------------- Sign-up

data class SignUpErrors(
    val name: CredentialError? = null,
    val email: CredentialError? = null,
    val password: CredentialError? = null,
) {
    val isValid: Boolean get() = name == null && email == null && password == null
}

/** Same rules as the server, checked on the phone first so obvious mistakes need no network trip. */
class ValidateSignUpUseCase(private val credentials: ValidateCredentialsUseCase = ValidateCredentialsUseCase()) {
    operator fun invoke(name: String, email: String, password: String): SignUpErrors {
        val emailAndPassword = credentials(email, password)
        return SignUpErrors(
            name = when {
                name.isBlank() -> CredentialError.NameBlank
                name.trim().length > MAX_NAME_LENGTH -> CredentialError.NameTooLong
                else -> null
            },
            email = emailAndPassword.email,
            password = emailAndPassword.password,
        )
    }

    companion object {
        const val MAX_NAME_LENGTH = 100
    }
}

sealed interface SignUpResult {
    data class Success(val user: User) : SignUpResult
    data class Invalid(val errors: SignUpErrors) : SignUpResult
    data class Failure(val message: String) : SignUpResult
}

class SignUpUseCase(
    private val auth: AuthRepository,
    private val validate: ValidateSignUpUseCase = ValidateSignUpUseCase(),
) {
    suspend operator fun invoke(name: String, email: String, password: String): SignUpResult {
        val errors = validate(name, email, password)
        if (!errors.isValid) return SignUpResult.Invalid(errors)
        return auth.register(name.trim(), email.trim(), password).fold(
            onSuccess = { SignUpResult.Success(it) },
            onFailure = { SignUpResult.Failure(it.message ?: Strings.Errors.SIGN_UP_FAILED) },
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
            EditType.Gaming -> Strings.Briefs.GAMING
            EditType.Shorts -> Strings.Briefs.SHORTS
            EditType.YouTube -> Strings.Briefs.YOUTUBE
            EditType.Podcast -> Strings.Briefs.PODCAST
        },
        aspectRatio = if (type == EditType.Shorts) AspectRatio.Portrait else AspectRatio.Landscape,
        targetLength = when (type) {
            EditType.Shorts -> TargetLength.OneMinute
            // A gaming edit is a highlight reel: let the AI pick its length from the footage.
            EditType.Gaming -> TargetLength.Auto
            else -> TargetLength.TenMinutes
        },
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
        // Several Shorts: about half a minute more for each extra one rendered.
        val shorts = if (settings.makesShorts) (settings.shortsCount - 1) * 0.5 else 0.0
        val minutes = (1.5 + sourceMinutes * 0.04 + perTool) * lengthFactor + shorts
        return ceil(minutes).toInt().coerceAtLeast(1)
    }
}

enum class EditSettingsError { BriefTooShort, NoTools }

sealed interface StartEditResult {
    data class Started(val jobId: String, val projectId: String) : StartEditResult
    data class Invalid(val error: EditSettingsError) : StartEditResult

    /** The project couldn't be created, e.g. the server is unreachable. [message] is shown to the user. */
    data class Failed(val message: String) : StartEditResult
}

class StartAiEditUseCase(
    private val projects: ProjectRepository,
    private val jobs: EditJobRepository,
) {
    suspend operator fun invoke(media: MediaFile, settings: EditSettings): StartEditResult {
        validate(settings)?.let { return StartEditResult.Invalid(it) }
        val project = try {
            projects.createProject(
                title = titleFromFileName(media.fileName),
                settings = settings,
                sourceDurationSeconds = media.durationSeconds,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return StartEditResult.Failed(e.message ?: Strings.Errors.PROJECT_CREATE_FAILED)
        }
        val jobId = try {
            jobs.startJob(project, media.id, settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return StartEditResult.Failed(e.message ?: Strings.Errors.JOB_FAILED)
        }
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
    suspend operator fun invoke(projectId: String, settings: ExportSettings, onProgress: (ExportProgress) -> Unit = {}): ExportOutcome {
        if (settings.destinations.isEmpty()) return ExportOutcome.NoDestination
        return exports.export(projectId, settings, onProgress).fold(
            onSuccess = { ExportOutcome.Success(it) },
            onFailure = { ExportOutcome.Failure(it.message ?: Strings.Errors.EXPORT_FAILED) },
        )
    }
}

/** Platforms (not "save to device") the video was published to. */
fun ExportResult.platformCount(): Int = publishedTo.count { it.isPlatform }

fun Set<Destination>.platformCount(): Int = count { it.isPlatform }

/** A ready-made starting point on the AI settings screen ("Valorant montage", "Podcast clip"...). */
data class EditTemplate(
    val name: String,
    val brief: String,
    val aspectRatio: AspectRatio,
    val targetLength: TargetLength,
    val tools: Set<AiTool>,
    val montage: MontageType = MontageType.None,
) {
    companion object {
        private val all = AiTool.entries.toSet()

        fun forType(type: EditType): List<EditTemplate> = when (type) {
            EditType.Gaming -> listOf(
                EditTemplate(Strings.Templates.MONTAGE, Strings.Templates.MONTAGE_BRIEF, AspectRatio.Landscape, TargetLength.OneMinute, all - AiTool.RemoveFillers, MontageType.Kills),
                EditTemplate(Strings.Templates.GAMING_SHORT, Strings.Templates.GAMING_SHORT_BRIEF, AspectRatio.Portrait, TargetLength.OneMinute, all),
                EditTemplate(Strings.Templates.FULL_GAME, Strings.Templates.FULL_GAME_BRIEF, AspectRatio.Landscape, TargetLength.Full, all - AiTool.Music),
            )
            EditType.Shorts -> listOf(
                EditTemplate(Strings.Templates.VIRAL_SHORT, Strings.Templates.VIRAL_SHORT_BRIEF, AspectRatio.Portrait, TargetLength.OneMinute, all),
                EditTemplate(Strings.Templates.TALKING_SHORT, Strings.Templates.TALKING_SHORT_BRIEF, AspectRatio.Portrait, TargetLength.OneMinute, all - AiTool.HypeFx),
            )
            EditType.YouTube -> listOf(
                EditTemplate(Strings.Templates.VLOG, Strings.Templates.VLOG_BRIEF, AspectRatio.Landscape, TargetLength.TenMinutes, all - AiTool.HypeFx),
                EditTemplate(Strings.Templates.TUTORIAL, Strings.Templates.TUTORIAL_BRIEF, AspectRatio.Landscape, TargetLength.Auto, all - AiTool.Music - AiTool.HypeFx),
                EditTemplate(Strings.Templates.SHORT_FROM_LONG, Strings.Templates.SHORT_FROM_LONG_BRIEF, AspectRatio.Portrait, TargetLength.OneMinute, all),
            )
            EditType.Podcast -> listOf(
                EditTemplate(Strings.Templates.PODCAST_CLIP, Strings.Templates.PODCAST_CLIP_BRIEF, AspectRatio.Portrait, TargetLength.OneMinute, all - AiTool.Music),
                EditTemplate(Strings.Templates.FULL_EPISODE, Strings.Templates.FULL_EPISODE_BRIEF, AspectRatio.Landscape, TargetLength.Full, all - AiTool.Music - AiTool.HypeFx),
            )
        }
    }
}

// ----------------------------------------------------------------- Opening a project

/** Where tapping a project goes. */
sealed interface ProjectDestination {
    data class Editor(val projectId: String) : ProjectDestination
    /** The project is being edited: its progress screen. */
    data class Processing(val jobId: String) : ProjectDestination
}

/**
 * A project being edited opens its progress screen (the percentage, the steps, "Watch live"),
 * not the Editor; once the edit has finished it opens the Editor as usual.
 */
class OpenProjectUseCase(private val editJobs: com.clipforge.app.domain.repository.EditJobRepository?) {
    suspend operator fun invoke(project: com.clipforge.app.domain.model.Project): ProjectDestination {
        if (project.status == com.clipforge.app.domain.model.ProjectStatus.Editing && editJobs != null) {
            val jobId = try {
                editJobs.activeJobFor(project)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (jobId != null) return ProjectDestination.Processing(jobId)
        }
        return ProjectDestination.Editor(project.id)
    }
}
