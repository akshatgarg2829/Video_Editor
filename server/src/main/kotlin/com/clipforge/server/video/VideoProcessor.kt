package com.clipforge.server.video

import java.nio.file.Path

/** The steps a processor reports, in order. */
enum class ProcessingStep { Analysing, FindingSilences, Cutting, Rendering }

/** Thrown when an edit can't be made; [message] is shown to the user. */
class VideoProcessingException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What came out of an edit. */
data class ProcessedVideo(val durationSeconds: Int, val sizeBytes: Long)

/**
 * Turns the uploaded footage at [input] into the edited video at [output].
 * [onProgress] is told the current step and how far it is (0.0–1.0).
 *
 * The real one is [FfmpegVideoProcessor]; tests use a fake that finishes instantly.
 */
interface VideoProcessor {
    suspend fun process(
        input: Path,
        output: Path,
        request: EditRequest,
        onProgress: suspend (ProcessingStep, Double) -> Unit,
    ): ProcessedVideo

    /** Saves one typical frame of the video at [input] as a small JPEG (480 px wide) at [output]. */
    suspend fun thumbnail(input: Path, output: Path)
}
