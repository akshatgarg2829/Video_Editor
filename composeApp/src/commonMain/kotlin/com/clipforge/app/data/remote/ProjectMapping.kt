package com.clipforge.app.data.remote

import com.clipforge.app.domain.model.AiSuggestion
import com.clipforge.app.domain.model.AspectRatio
import com.clipforge.app.domain.model.EditReport
import com.clipforge.app.domain.model.EditType
import com.clipforge.app.domain.model.Project
import com.clipforge.app.domain.model.ProjectStatus
import com.clipforge.app.domain.util.relativeTimeLabel
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * Converts between the server's JSON words ("gaming", "editing") and the app's enums.
 * Kept in one place so a new value only needs adding here. An unknown value from a newer
 * server falls back to a safe default instead of crashing an older app.
 */

private val editTypes = mapOf(
    EditType.YouTube to "youtube",
    EditType.Shorts to "shorts",
    EditType.Gaming to "gaming",
    EditType.Podcast to "podcast",
)
private val statuses = mapOf(
    ProjectStatus.Draft to "draft",
    ProjectStatus.Editing to "editing",
    ProjectStatus.Ready to "ready",
)
private val aspectRatios = mapOf(
    AspectRatio.Landscape to "landscape",
    AspectRatio.Portrait to "portrait",
    AspectRatio.Square to "square",
)

val EditType.apiValue: String get() = editTypes.getValue(this)
val ProjectStatus.apiValue: String get() = statuses.getValue(this)
val AspectRatio.apiValue: String get() = aspectRatios.getValue(this)

private fun <T> Map<T, String>.fromApi(value: String, fallback: T): T =
    entries.firstOrNull { it.value == value }?.key ?: fallback

fun EditSummaryDto.toDomain() = EditReport(
    title = title,
    description = description,
    tags = tags,
    actions = actions,
    highlights = highlights.map { h ->
        val s = h.atSeconds.toInt()
        "${s / 60}:${(s % 60).toString().padStart(2, '0')} ${h.label}"
    },
    suggestions = suggestions.map { AiSuggestion(it.id, it.title, it.detail, it.changes) },
    planner = planner,
    videoKind = videoKind,
    understood = understood,
    seen = seen.map { com.clipforge.app.domain.model.SeenThing(it.label, it.seconds) },
    shorts = shorts.mapNotNull { s -> s.mediaId?.let { com.clipforge.app.domain.model.ShortClip(s.index, s.title, s.sourceStart, s.seconds, it) } },
)

/** "2025-12-16T10:00:00Z" → "10 min ago" (empty if it can't be read). */
@OptIn(ExperimentalTime::class)
fun agoLabel(iso: String, nowMillis: Long): String =
    runCatching { Instant.parse(iso).toEpochMilliseconds() }.getOrNull()?.let { relativeTimeLabel((nowMillis - it) / 1000) } ?: ""

/** How many placeholder thumbnail gradients the UI has (see VideoThumb). */
private const val THUMBNAIL_COUNT = 6

/**
 * Server project → app project.
 * @param nowMillis the current time (milliseconds since 1970), to turn `updatedAt` into "10 min ago".
 * @param progressPercent AI-edit progress kept on the phone (the server doesn't track it yet).
 */
@OptIn(ExperimentalTime::class)
fun ProjectDto.toDomain(nowMillis: Long, progressPercent: Int = 0): Project {
    val updatedMillis = runCatching { Instant.parse(updatedAt).toEpochMilliseconds() }.getOrNull()
    return Project(
        id = id,
        title = title,
        type = editTypes.fromApi(type, EditType.YouTube),
        status = statuses.fromApi(status, ProjectStatus.Draft),
        durationSeconds = durationSeconds,
        sourceDurationSeconds = sourceDurationSeconds,
        updatedLabel = updatedMillis?.let { relativeTimeLabel((nowMillis - it) / 1000) } ?: "",
        progressPercent = progressPercent,
        aspectRatio = aspectRatios.fromApi(aspectRatio, AspectRatio.Landscape),
        // Same project, same colour, every time.
        thumbnailIndex = id.hashCode().mod(THUMBNAIL_COUNT),
        thumbnailUrl = thumbnailUrl,
        folder = folder,
        publishTitle = publishTitle,
        publishDescription = publishDescription,
        publishTags = publishTags,
        updatedAtMillis = updatedMillis ?: 0,
    )
}
