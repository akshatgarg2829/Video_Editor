package com.clipforge.server.video

import com.clipforge.server.captions.Transcript
import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.EditSummary
import java.nio.file.Path

/** The steps an edit reports, in order. */
enum class ProcessingStep { Analysing, Transcribing, Planning, Rendering }

/** Thrown when an edit can't be made; [message] is shown to the user. */
class VideoProcessingException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** What came out of an edit. */
data class ProcessedVideo(
    val durationSeconds: Int,
    val sizeBytes: Long,
    /** What's said in the edit, on its own timeline (null: no speech or no speech-to-text). */
    val captions: Transcript? = null,
    /** Captions are drawn into the picture (the app then doesn't draw them again). */
    val burnedCaptions: Boolean = false,
    val summary: EditSummary = EditSummary.Empty,
    /** The output second with the best moment, for the thumbnail. */
    val thumbnailAt: Double = 0.0,
    /** The measurements of the footage, to save for the next edit of the same video. */
    val analysis: Analysis? = null,
)

/**
 * Turns the uploaded footage at [input] into the edited video at [output].
 * [onProgress] is told the current step and how far it is (0.0–1.0).
 *
 * The real one is [com.clipforge.server.engine.AiEditEngine]; tests use a fake that finishes instantly.
 */
interface VideoProcessor {
    suspend fun process(
        input: Path,
        output: Path,
        request: EditRequest,
        workDir: Path,
        /** Measurements from an earlier edit of the same footage, to skip analysing it again. */
        cached: Analysis?,
        onProgress: suspend (ProcessingStep, Double) -> Unit,
    ): ProcessedVideo

    /** Saves the frame at [atSeconds] of [video] as a small JPEG (480 px wide) at [output]. */
    suspend fun thumbnail(video: Path, atSeconds: Double, output: Path)
}
