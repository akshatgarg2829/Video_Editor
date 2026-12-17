package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AccountSettings
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.CaptionLine
import com.clipforge.app.domain.model.CaptionLook
import com.clipforge.app.domain.model.CaptionMode
import com.clipforge.app.domain.model.CaptionPosition
import com.clipforge.app.domain.model.CoverPicture
import com.clipforge.app.domain.model.EditEstimate
import com.clipforge.app.domain.model.EditTimeline
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.EditVersion
import com.clipforge.app.domain.model.FrameRate
import com.clipforge.app.domain.model.MusicChoice
import com.clipforge.app.domain.model.MusicMood
import com.clipforge.app.domain.model.OverlayPreset
import com.clipforge.app.domain.model.PickedImage
import com.clipforge.app.domain.model.PlanTier
import com.clipforge.app.domain.model.Profile
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.StudioTimeline
import com.clipforge.app.domain.model.TextOverlay
import com.clipforge.app.domain.model.TimelineClip
import com.clipforge.app.domain.model.VideoQuality
import com.clipforge.app.domain.repository.EditJobRepository
import com.clipforge.app.domain.repository.ProfileRepository
import com.clipforge.app.domain.repository.ServerFeatures
import com.clipforge.app.domain.repository.StudioRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

// ---------------------------------------------------------------- JSON ↔ app

fun EditTimelineDto.toDomain() = EditTimeline(
    clips = clips.map { TimelineClip(it.start, it.end, it.speed, it.zoom, it.flash) },
    captionMode = CaptionMode.entries.firstOrNull { it.apiValue == captionStyle } ?: CaptionMode.Auto,
    captionLook = CaptionLook(
        captionLook.font, captionLook.color, captionLook.highlight, captionLook.size,
        CaptionPosition.entries.firstOrNull { it.apiValue == captionLook.position } ?: CaptionPosition.Bottom,
    ),
    captionEdits = captionEdits.map { CaptionLine(it.start, it.end, it.text) },
    overlays = overlays.map { o -> TextOverlay(o.text, o.start, o.end, OverlayPreset.entries.firstOrNull { it.apiValue == o.preset } ?: OverlayPreset.Title) },
    music = MusicChoice(MusicMood.entries.firstOrNull { it.apiValue == music.mood } ?: MusicMood.None, music.volume, music.start),
)

fun EditTimeline.toDto() = EditTimelineDto(
    clips = clips.map { TimelineClipDto(it.start, it.end, it.speed, it.zoom, it.flash) },
    captionStyle = captionMode.apiValue,
    captionLook = CaptionLookDto(captionLook.font, captionLook.color, captionLook.highlight, captionLook.size, captionLook.position.apiValue),
    captionEdits = captionEdits.map { CaptionLineDto(it.start, it.end, it.text) },
    overlays = overlays.map { TextOverlayDto(it.text, it.start, it.end, it.preset.apiValue) },
    music = MusicChoiceDto(music.mood.apiValue, music.volume, music.start),
)

fun TimelineDto.toDomain() = StudioTimeline(
    versionId = versionId,
    aspectRatio = AspectRatio.entries.firstOrNull { it.apiValue == aspectRatio } ?: AspectRatio.Landscape,
    sourceSeconds = sourceSeconds,
    waveform = waveform,
    waveformStep = waveformStep,
    filmstripUrl = filmstripUrl,
    filmstripFrames = filmstripFrames,
    sourceUrl = sourceUrl,
    editUrl = editUrl,
    burnedCaptions = burnedCaptions,
    timeline = timeline.toDomain(),
    captions = captions.map { CaptionLine(it.start, it.end, it.text) },
)

private val qualities = mapOf(VideoQuality.HD to "hd", VideoQuality.FullHD to "fullhd", VideoQuality.UltraHD to "uhd")

fun UserSettingsDto.toDomain() = AccountSettings(
    emailNotifications = emailNotifications,
    pushNotifications = pushNotifications,
    wifiOnlyUploads = wifiOnlyUploads,
    defaultQuality = qualities.entries.firstOrNull { it.value == defaultQuality }?.key ?: VideoQuality.FullHD,
    defaultFrameRate = if (defaultFps == 60) FrameRate.Fps60 else FrameRate.Fps30,
    captionMode = CaptionMode.entries.firstOrNull { it.apiValue == captionStyle } ?: CaptionMode.Auto,
    captionLanguage = captionLanguage,
    onboardingDone = onboardingDone,
)

fun AccountSettings.toDto() = UserSettingsDto(
    emailNotifications = emailNotifications,
    pushNotifications = pushNotifications,
    wifiOnlyUploads = wifiOnlyUploads,
    defaultQuality = qualities.getValue(defaultQuality),
    defaultFps = if (defaultFrameRate == FrameRate.Fps60) 60 else 30,
    captionStyle = captionMode.apiValue,
    captionLanguage = captionLanguage,
    onboardingDone = onboardingDone,
)

fun ProfileDto.toDomain() = Profile(
    user = user.toDomain(),
    emailVerified = emailVerified,
    avatarUrl = avatarUrl,
    plan = if (plan == "pro") PlanTier.Pro else PlanTier.Free,
    planLabel = planLabel,
    minutesUsed = minutesUsed,
    minutesTotal = minutesTotal,
    storageBytes = storageBytes,
    storageFiles = storageFiles,
    storageLimitGb = storageLimitGb,
    googleLinked = googleLinked,
    settings = settings.toDomain(),
    trainingEnabled = trainingEnabled,
)

fun TrainingStatsDto.toDomain() = com.clipforge.app.domain.model.TrainingStats(samples, corrected, confirmed, seconds)

// ---------------------------------------------------------------- repositories

class RemoteStudioRepository(
    private val api: StudioApi,
    private val projects: RemoteProjectRepository,
    private val jobs: EditJobRepository,
    private val now: () -> Long = @OptIn(ExperimentalTime::class) { Clock.System.now().toEpochMilliseconds() },
) : StudioRepository {
    override suspend fun timeline(projectId: String): StudioTimeline = api.timeline(projectId).toDomain()

    override suspend fun renderManual(projectId: String, timeline: EditTimeline): String {
        val job = api.manual(projectId, timeline.toDto())
        projects.getProject(projectId)?.let { jobs.follow(job.id, it) }
        return job.id
    }

    override suspend fun versions(projectId: String): List<EditVersion> = api.versions(projectId).versions.map {
        EditVersion(it.id, it.label, it.detail, it.durationSeconds, it.current, agoLabel(it.createdAt, now()), it.thumbnailUrl)
    }

    override suspend fun restoreVersion(projectId: String, versionId: String) {
        projects.putInCache(projects.fromServer(api.restore(projectId, versionId)))
    }

    override suspend fun duplicate(projectId: String): Project = projects.fromServer(api.duplicate(projectId)).also(projects::putInCache)

    override suspend fun deleteMany(ids: List<String>): Int {
        val deleted = api.deleteMany(ids).deleted
        projects.removeFromCache(ids)
        return deleted
    }

    override suspend fun makeVariant(projectId: String, type: EditType): String {
        val result = api.variant(projectId, type.apiValue)
        val project = projects.fromServer(result.project)
        projects.putInCache(project)
        jobs.follow(result.job.id, project)
        return result.job.id
    }

    override suspend fun cover(projectId: String, atSeconds: Double, text: String, look: String): CoverPicture =
        api.cover(projectId, CoverRequestDto(atSeconds, text, look)).let { CoverPicture(it.url, it.fileName) }

    override suspend fun estimate(mediaIds: List<String>, captions: Boolean): EditEstimate =
        api.estimate(mediaIds, captions).let { EditEstimate(it.minutes, it.minutesLeft, it.fits, it.estimatedSeconds) }

    override suspend fun cancelJob(jobId: String) = api.cancel(jobId)

    override suspend fun updateDetails(
        projectId: String,
        title: String?,
        folder: String?,
        publishTitle: String?,
        publishDescription: String?,
        publishTags: List<String>?,
    ): Project {
        val saved = projects.updateRemote(projectId, UpdateProjectRequestDto(title = title, folder = folder, publishTitle = publishTitle, publishDescription = publishDescription, publishTags = publishTags))
        projects.putInCache(saved)
        return saved
    }

    override suspend fun refreshProjects() = projects.reload()

    override suspend fun confirmCaptions(projectId: String) = api.confirmCaptions(projectId).stats.toDomain()
}

class RemoteProfileRepository(private val api: ProfileApi) : ProfileRepository {
    private val state = MutableStateFlow<Profile?>(null)
    override val profile: StateFlow<Profile?> = state.asStateFlow()
    private var features: ServerFeatures? = null

    override suspend fun refresh(): Profile = api.profile().toDomain().also { state.value = it }

    override suspend fun updateSettings(transform: (AccountSettings) -> AccountSettings): AccountSettings {
        val current = state.value?.settings ?: refresh().settings
        val wanted = transform(current)
        state.value = state.value?.copy(settings = wanted) // the switch moves at once
        val saved = try {
            api.saveSettings(wanted.toDto()).toDomain()
        } catch (e: ApiException) {
            state.value = state.value?.copy(settings = current) // put it back
            throw e
        }
        state.value = state.value?.copy(settings = saved)
        return saved
    }

    override suspend fun uploadAvatar(image: PickedImage): Profile = api.uploadAvatar(image.bytes, image.mimeType).toDomain().also { state.value = it }

    override suspend fun removeAvatar(): Profile = api.removeAvatar().toDomain().also { state.value = it }

    override suspend fun sendVerification() = api.sendVerification()

    override suspend fun verifyEmail(code: String) {
        api.verifyEmail(code.trim())
        state.value = state.value?.copy(emailVerified = true)
    }

    override suspend fun features(): ServerFeatures = features ?: api.config().let {
        ServerFeatures(it.googleClientId, it.billingEnabled, it.productIds)
    }.also { features = it }

    override suspend fun trainingStats() = api.trainingStats().takeIf { it.enabled }?.toDomain()

    override suspend fun verifyPurchase(productId: String, purchaseToken: String): Profile =
        api.verifyPurchase(productId, purchaseToken).toDomain().also { state.value = it }
}
