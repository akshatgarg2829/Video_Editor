package com.clipforge.app.domain

import com.clipforge.app.data.fake.FakeEditJobRepository
import com.clipforge.app.data.fake.FakeExportRepository
import com.clipforge.app.data.fake.InMemoryProjectRepository
import com.clipforge.app.domain.model.AiTool
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.Destination
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.ExportSettings
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.model.TargetLength
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.usecase.CredentialError
import com.clipforge.app.domain.usecase.DefaultEditSettingsUseCase
import com.clipforge.app.domain.usecase.EditSettingsError
import com.clipforge.app.domain.usecase.EstimateExportSizeUseCase
import com.clipforge.app.domain.usecase.EstimateRenderMinutesUseCase
import com.clipforge.app.domain.usecase.ExportAndPublishUseCase
import com.clipforge.app.domain.usecase.ExportOutcome
import com.clipforge.app.domain.usecase.FilterProjectsUseCase
import com.clipforge.app.domain.usecase.LoginResult
import com.clipforge.app.domain.usecase.LoginUseCase
import com.clipforge.app.domain.usecase.SignUpResult
import com.clipforge.app.domain.usecase.SignUpUseCase
import com.clipforge.app.domain.usecase.ValidateSignUpUseCase
import com.clipforge.app.domain.usecase.StartAiEditUseCase
import com.clipforge.app.domain.usecase.ProjectDestination
import com.clipforge.app.domain.usecase.OpenProjectUseCase
import com.clipforge.app.domain.usecase.StartEditResult
import com.clipforge.app.domain.usecase.ValidateCredentialsUseCase
import com.clipforge.app.strings.Strings
import com.clipforge.app.testutil.FailingExportRepository
import com.clipforge.app.testutil.RecordingAuthRepository
import com.clipforge.app.testutil.project
import com.clipforge.app.testutil.sampleMedia
import kotlinx.coroutines.test.runTest
import com.clipforge.app.domain.repository.ProjectRepository
import com.clipforge.app.domain.model.EditSettings
import com.clipforge.app.domain.model.Project
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ValidateCredentialsUseCaseTest {
    private val validate = ValidateCredentialsUseCase()

    @Test fun acceptsValidCredentials() = assertTrue(validate("you@example.com", "password1").isValid)

    @Test fun rejectsBlankFields() {
        val errors = validate(" ", "")
        assertEquals(CredentialError.EmailBlank, errors.email)
        assertEquals(CredentialError.PasswordBlank, errors.password)
    }

    @Test fun rejectsMalformedEmail() {
        listOf("you", "you@", "you@example", "@example.com", "you @example.com").forEach {
            assertEquals(CredentialError.EmailInvalid, validate(it, "password1").email, it)
        }
    }

    @Test fun trimsEmailBeforeChecking() = assertNull(validate("  you@example.com ", "password1").email)

    @Test fun rejectsShortPassword() = assertEquals(CredentialError.PasswordTooShort, validate("you@example.com", "1234567").password)
}

class LoginUseCaseTest {
    @Test fun invalidInputDoesNotCallRepository() = runTest {
        val auth = RecordingAuthRepository()
        val result = LoginUseCase(auth)("bad", "123")
        assertIs<LoginResult.Invalid>(result)
        assertTrue(auth.loginCalls.isEmpty())
    }

    @Test fun successReturnsUserAndTrimsEmail() = runTest {
        val auth = RecordingAuthRepository()
        val result = LoginUseCase(auth)(" you@example.com ", "password1")
        assertIs<LoginResult.Success>(result)
        assertEquals("you@example.com" to "password1", auth.loginCalls.single())
    }

    @Test fun repositoryFailureBecomesFailure() = runTest {
        val auth = RecordingAuthRepository(loginResult = Result.failure<User>(IllegalArgumentException(Strings.Errors.WRONG_CREDENTIALS)))
        val result = LoginUseCase(auth)("you@example.com", "password1")
        assertEquals(LoginResult.Failure(Strings.Errors.WRONG_CREDENTIALS), result)
    }
}

class ValidateSignUpUseCaseTest {
    private val validate = ValidateSignUpUseCase()

    @Test fun validInputHasNoErrors() {
        assertTrue(validate("Ravi", "ravi@example.com", "secret-123").isValid)
    }

    @Test fun blankNameIsAnError() {
        assertEquals(CredentialError.NameBlank, validate("   ", "ravi@example.com", "secret-123").name)
    }

    @Test fun nameLongerThanTheServerAllowsIsAnError() {
        val long = "a".repeat(ValidateSignUpUseCase.MAX_NAME_LENGTH + 1)
        assertEquals(CredentialError.NameTooLong, validate(long, "ravi@example.com", "secret-123").name)
    }

    @Test fun usesTheSameEmailAndPasswordRulesAsLogin() {
        val errors = validate("Ravi", "nope", "short")
        assertEquals(CredentialError.EmailInvalid, errors.email)
        assertEquals(CredentialError.PasswordTooShort, errors.password)
    }
}

class SignUpUseCaseTest {
    @Test fun invalidInputDoesNotCallRepository() = runTest {
        val auth = RecordingAuthRepository()
        assertIs<SignUpResult.Invalid>(SignUpUseCase(auth)("", "bad", "123"))
        assertTrue(auth.registerCalls.isEmpty())
    }

    @Test fun successTrimsNameAndEmail() = runTest {
        val auth = RecordingAuthRepository()
        val result = SignUpUseCase(auth)(" Ravi ", " ravi@example.com ", "secret-123")
        assertIs<SignUpResult.Success>(result)
        assertEquals(Triple("Ravi", "ravi@example.com", "secret-123"), auth.registerCalls.single())
    }

    @Test fun repositoryFailureBecomesFailure() = runTest {
        val auth = RecordingAuthRepository(loginResult = Result.failure<User>(IllegalStateException(Strings.Errors.EMAIL_TAKEN)))
        val result = SignUpUseCase(auth)("Ravi", "ravi@example.com", "secret-123")
        assertEquals(SignUpResult.Failure(Strings.Errors.EMAIL_TAKEN), result)
    }
}

class FilterProjectsUseCaseTest {
    private val filter = FilterProjectsUseCase()
    private val projects = listOf(
        project("1", "Minecraft Hardcore", EditType.Gaming),
        project("2", "Morning Vlog", EditType.YouTube),
        project("3", "Valorant Ace", EditType.Gaming),
    )

    @Test fun allWhenNoFilter() = assertEquals(3, filter(projects, null, "").size)

    @Test fun byType() = assertEquals(listOf("1", "3"), filter(projects, EditType.Gaming, "").map { it.id })

    @Test fun byQueryIgnoringCaseAndSpaces() = assertEquals(listOf("2"), filter(projects, null, "  vLOG ").map { it.id })

    @Test fun typeAndQueryCombine() {
        assertEquals(listOf("3"), filter(projects, EditType.Gaming, "ace").map { it.id })
        assertTrue(filter(projects, EditType.Podcast, "ace").isEmpty())
    }
}

class EditSettingsUseCasesTest {
    @Test fun shortsDefaultToVerticalOneMinute() {
        val s = DefaultEditSettingsUseCase()(EditType.Shorts)
        assertEquals(AspectRatio.Portrait, s.aspectRatio)
        assertEquals(TargetLength.OneMinute, s.targetLength)
        assertEquals(AiTool.defaults, s.tools)
        assertTrue(s.brief.isNotBlank())
    }

    @Test fun longFormDefaultsToLandscapeTenMinutes() {
        listOf(EditType.YouTube, EditType.Podcast).forEach {
            val s = DefaultEditSettingsUseCase()(it)
            assertEquals(AspectRatio.Landscape, s.aspectRatio)
            assertEquals(TargetLength.TenMinutes, s.targetLength)
        }
    }

    @Test fun gamingLetsTheAiPickTheReelLength() {
        val s = DefaultEditSettingsUseCase()(EditType.Gaming)
        assertEquals(AspectRatio.Landscape, s.aspectRatio)
        assertEquals(TargetLength.Auto, s.targetLength)
        assertEquals(null, s.targetLength.seconds)
    }

    @Test fun estimateGrowsWithToolsAndIsAtLeastOneMinute() {
        val base = DefaultEditSettingsUseCase()(EditType.Gaming)
        val estimate = EstimateRenderMinutesUseCase()
        val few = estimate(base.copy(tools = setOf(AiTool.Captions)), 2526)
        val many = estimate(base.copy(tools = AiTool.entries.toSet()), 2526)
        assertTrue(many > few)
        assertTrue(estimate(base.copy(tools = emptySet(), targetLength = TargetLength.OneMinute), 0) >= 1)
    }

    @Test fun exportSizeScalesWithQualityAndFrameRate() {
        val size = EstimateExportSizeUseCase()
        assertEquals(1.2, size(600, VideoQuality.FullHD, FrameRate.Fps60), 0.0001)
        assertEquals(3.9 * 0.7, size(600, VideoQuality.UltraHD, FrameRate.Fps30), 0.0001)
        assertEquals(0.6, size(300, VideoQuality.FullHD, FrameRate.Fps60), 0.0001)
    }
}

class StartAiEditUseCaseTest {
    // A 10-minute length is set on purpose (Gaming's default is Auto).
    private val settings = DefaultEditSettingsUseCase()(EditType.Gaming).copy(targetLength = TargetLength.TenMinutes)

    @Test fun rejectsShortBrief() = runTest {
        val repo = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val useCase = StartAiEditUseCase(repo, FakeEditJobRepository(repo, backgroundScope))
        assertEquals(StartEditResult.Invalid(EditSettingsError.BriefTooShort), useCase(sampleMedia, settings.copy(brief = " short ")))
    }

    @Test fun rejectsNoTools() = runTest {
        val repo = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val useCase = StartAiEditUseCase(repo, FakeEditJobRepository(repo, backgroundScope))
        assertEquals(StartEditResult.Invalid(EditSettingsError.NoTools), useCase(sampleMedia, settings.copy(tools = emptySet())))
    }

    @Test fun aProjectBeingEditedOpensItsProgressThenTheEditor() = runTest {
        val repo = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val jobs = FakeEditJobRepository(repo, backgroundScope, tickMs = 100_000)
        val started = assertIs<StartEditResult.Started>(StartAiEditUseCase(repo, jobs)(sampleMedia, settings))
        val editing = repo.getProject(started.projectId)!!
        assertEquals(ProjectStatus.Editing, editing.status)
        assertEquals(ProjectDestination.Processing(started.jobId), OpenProjectUseCase(jobs)(editing))
        // Finished (or nothing running): the Editor, as usual.
        assertEquals(ProjectDestination.Editor(editing.id), OpenProjectUseCase(jobs)(editing.copy(status = ProjectStatus.Ready)))
        assertEquals(ProjectDestination.Editor(editing.id), OpenProjectUseCase(null)(editing))
    }

    @Test fun createsProjectNamedAfterFileAndStartsJob() = runTest {
        val repo = InMemoryProjectRepository(emptyList(), latencyMs = 0)
        val useCase = StartAiEditUseCase(repo, FakeEditJobRepository(repo, backgroundScope))
        val result = assertIs<StartEditResult.Started>(useCase(sampleMedia, settings))
        val created = repo.getProject(result.projectId)!!
        assertEquals("Gameplay raw 0412", created.title)
        assertEquals(ProjectStatus.Editing, created.status)
        assertEquals(600, created.durationSeconds)
        assertEquals(2526, created.sourceDurationSeconds)
    }

    @Test fun reportsWhenTheProjectCantBeCreated() = runTest {
        val repo = object : ProjectRepository by InMemoryProjectRepository(emptyList(), latencyMs = 0) {
            override suspend fun createProject(title: String, settings: EditSettings, sourceDurationSeconds: Int): Project =
                throw IllegalStateException("Can't reach the server.")
        }
        val useCase = StartAiEditUseCase(repo, FakeEditJobRepository(repo, backgroundScope))

        assertEquals(StartEditResult.Failed("Can't reach the server."), useCase(sampleMedia, settings))
    }
}

class ExportAndPublishUseCaseTest {
    private val settings = ExportSettings(VideoQuality.FullHD, FrameRate.Fps60, setOf(Destination.YouTube))

    @Test fun needsADestination() = runTest {
        val useCase = ExportAndPublishUseCase(FailingExportRepository("unused"))
        assertEquals(ExportOutcome.NoDestination, useCase("1", settings.copy(destinations = emptySet())))
    }

    @Test fun mapsFailure() = runTest {
        val useCase = ExportAndPublishUseCase(FailingExportRepository("Upload failed"))
        assertEquals(ExportOutcome.Failure("Upload failed"), useCase("1", settings))
    }

    @Test fun successMarksProjectReady() = runTest {
        val repo = InMemoryProjectRepository(listOf(project("1", status = ProjectStatus.Draft)), latencyMs = 0)
        val outcome = ExportAndPublishUseCase(FakeExportRepository(repo, latencyMs = 0))("1", settings)
        val result = assertIs<ExportOutcome.Success>(outcome).result
        assertEquals(setOf(Destination.YouTube), result.publishedTo)
        assertEquals(1.2, result.sizeGigabytes, 0.0001)
        assertEquals(ProjectStatus.Ready, repo.getProject("1")!!.status)
    }
}
