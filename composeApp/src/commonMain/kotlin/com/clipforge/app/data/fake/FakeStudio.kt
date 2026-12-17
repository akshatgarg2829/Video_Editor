package com.clipforge.app.data.fake

import com.clipforge.app.domain.model.AccountSettings
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.CaptionLine
import com.clipforge.app.domain.model.CoverPicture
import com.clipforge.app.domain.model.EditEstimate
import com.clipforge.app.domain.model.EditTimeline
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.EditVersion
import com.clipforge.app.domain.model.PickedImage
import com.clipforge.app.domain.model.PlanTier
import com.clipforge.app.domain.model.Profile
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.StudioTimeline
import com.clipforge.app.domain.model.TimelineClip
import com.clipforge.app.domain.model.User
import com.clipforge.app.domain.repository.ProfileRepository
import com.clipforge.app.domain.repository.ServerFeatures
import com.clipforge.app.domain.repository.StudioRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** An in-memory Studio for tests and previews: 60 s of footage, an AI edit of two clips. */
class FakeStudioRepository(
    var projects: MutableList<Project> = mutableListOf(),
) : StudioRepository {
    val rendered = mutableListOf<EditTimeline>()
    val cancelled = mutableListOf<String>()
    val details = mutableListOf<Pair<String, Map<String, Any?>>>()
    var restored: String? = null
    var failWith: String? = null
    var estimate = EditEstimate(minutes = 3, minutesLeft = 100, fits = true, estimatedSeconds = 90)
    var refreshFails = false
    var timeline = StudioTimeline(
        versionId = "job_1",
        aspectRatio = AspectRatio.Landscape,
        sourceSeconds = 60.0,
        waveform = List(120) { (it % 10) / 10f },
        waveformStep = 0.5,
        filmstripUrl = null,
        filmstripFrames = 0,
        sourceUrl = "https://example.test/source.mp4",
        editUrl = "https://example.test/edit.mp4",
        burnedCaptions = true,
        timeline = EditTimeline(listOf(TimelineClip(2.0, 10.0), TimelineClip(20.0, 32.0))),
        captions = listOf(CaptionLine(3.0, 4.6, "what a shot.")),
    )
    var versions = listOf(
        EditVersion("job_2", "Your edit", "Edited by hand", 14, current = true, timeLabel = "Just now"),
        EditVersion("job_1", "AI edit", "Cut 0:40", 20, current = false, timeLabel = "1h ago"),
    )

    private fun check() = failWith?.let { throw IllegalStateException(it) }

    override suspend fun timeline(projectId: String): StudioTimeline = check().let { timeline }
    override suspend fun renderManual(projectId: String, timeline: EditTimeline): String {
        check()
        rendered += timeline
        return "job_manual_${rendered.size}"
    }
    override suspend fun versions(projectId: String): List<EditVersion> = check().let { versions }
    override suspend fun restoreVersion(projectId: String, versionId: String) {
        check()
        restored = versionId
    }
    override suspend fun duplicate(projectId: String): Project {
        check()
        val p = projects.first { it.id == projectId }
        return p.copy(id = p.id + "_copy", title = p.title + " (copy)").also { projects.add(0, it) }
    }
    override suspend fun deleteMany(ids: List<String>): Int {
        check()
        val before = projects.size
        projects.removeAll { it.id in ids }
        return before - projects.size
    }
    override suspend fun makeVariant(projectId: String, type: EditType): String = check().let { "job_variant_${type.name}" }
    override suspend fun cover(projectId: String, atSeconds: Double, text: String, look: String): CoverPicture =
        check().let { CoverPicture("https://example.test/cover.jpg?at=$atSeconds&text=$text&look=$look", "cover.jpg") }
    override suspend fun estimate(mediaIds: List<String>, captions: Boolean): EditEstimate = check().let { estimate }
    override suspend fun cancelJob(jobId: String) {
        check()
        cancelled += jobId
    }
    override suspend fun updateDetails(projectId: String, title: String?, folder: String?, publishTitle: String?, publishDescription: String?, publishTags: List<String>?): Project {
        check()
        details += projectId to mapOf("title" to title, "folder" to folder, "publishTitle" to publishTitle, "publishDescription" to publishDescription, "publishTags" to publishTags)
        val i = projects.indexOfFirst { it.id == projectId }
        val current = projects.getOrNull(i) ?: Project(projectId, title ?: "", EditType.YouTube, com.clipforge.app.domain.model.ProjectStatus.Ready, 0, 0, "")
        val updated = current.copy(
            title = title ?: current.title,
            folder = folder?.let { it.ifBlank { null } } ?: current.folder,
            publishTitle = publishTitle ?: current.publishTitle,
            publishDescription = publishDescription ?: current.publishDescription,
            publishTags = publishTags ?: current.publishTags,
        )
        if (i >= 0) projects[i] = updated
        return updated
    }
    override suspend fun refreshProjects() {
        if (refreshFails) throw IllegalStateException("offline")
    }

    val confirmedProjects = mutableListOf<String>()
    override suspend fun confirmCaptions(projectId: String): com.clipforge.app.domain.model.TrainingStats {
        check()
        confirmedProjects += projectId
        return com.clipforge.app.domain.model.TrainingStats(samples = 12, corrected = 2, confirmed = 10, seconds = 95.0)
    }
}

/** An in-memory profile for tests and previews. */
class FakeProfileRepository(
    user: User = User("usr_1", "Ana Creator", "ana@example.test"),
    emailVerified: Boolean = false,
) : ProfileRepository {
    private val state = MutableStateFlow<Profile?>(
        Profile(user, emailVerified, null, PlanTier.Free, "Free plan", 30, 120, 2_500_000_000, 12, 10, false, AccountSettings()),
    )
    override val profile: StateFlow<Profile?> = state.asStateFlow()
    var features = ServerFeatures(googleClientId = "web-client.apps.googleusercontent.com", billingEnabled = true, productIds = listOf("clipforge_pro_monthly"))
    var sentCodes = 0
    var validCode = "123456"
    val purchases = mutableListOf<Pair<String, String>>()
    var uploaded: PickedImage? = null

    override suspend fun refresh(): Profile = state.value!!
    override suspend fun updateSettings(transform: (AccountSettings) -> AccountSettings): AccountSettings {
        val next = transform(state.value!!.settings)
        state.value = state.value!!.copy(settings = next)
        return next
    }
    override suspend fun uploadAvatar(image: PickedImage): Profile {
        uploaded = image
        return state.value!!.copy(avatarUrl = "https://example.test/avatar.jpg").also { state.value = it }
    }
    override suspend fun removeAvatar(): Profile = state.value!!.copy(avatarUrl = null).also { state.value = it }
    override suspend fun sendVerification() { sentCodes++ }
    override suspend fun verifyEmail(code: String) {
        if (code != validCode) throw IllegalStateException("That code is wrong or has expired. Ask for a new one.")
        state.value = state.value!!.copy(emailVerified = true)
    }
    override suspend fun features(): ServerFeatures = features
    override suspend fun verifyPurchase(productId: String, purchaseToken: String): Profile {
        if (!purchaseToken.startsWith("ok")) throw IllegalStateException("Google Play couldn't confirm this purchase.")
        purchases += productId to purchaseToken
        return state.value!!.copy(plan = PlanTier.Pro, planLabel = "Pro", minutesTotal = 1500).also { state.value = it }
    }
}
