package com.clipforge.server.captions

import kotlinx.serialization.Serializable

/** One line of captions: shown from [startMs] to [endMs] (milliseconds into the video). */
data class CaptionSegment(val startMs: Int, val endMs: Int, val text: String)

/** Everything said in a video: its language (e.g. "en", "hi") and the lines, in order. */
data class Transcript(val language: String, val segments: List<CaptionSegment>)

/** Reply to `GET /api/v1/media/{id}/captions`. */
@Serializable
data class CaptionsDto(
    val mediaId: String,
    val language: String,
    val segments: List<CaptionSegmentDto>,
)

@Serializable
data class CaptionSegmentDto(val startMs: Int, val endMs: Int, val text: String)

fun Transcript.toDto(mediaId: String) = CaptionsDto(
    mediaId = mediaId,
    language = language,
    segments = segments.map { CaptionSegmentDto(it.startMs, it.endMs, it.text) },
)
