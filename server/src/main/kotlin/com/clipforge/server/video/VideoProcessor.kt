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
    /** "Make 10 Shorts": Shorts 2…N (the first is the main [output]), in order. */
    val extras: List<ExtraVideo> = emptyList(),
)

/** One more finished video from the same edit (a Short of a series), not yet saved. */
data class ExtraVideo(val path: Path, val durationSeconds: Int, val sizeBytes: Long)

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

    /** Joins several clips, in order, into one video at [output] (several clips in one project). */
    suspend fun join(inputs: List<Path>, output: Path) {
        java.nio.file.Files.copy(inputs.first(), output, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    /** A strip of [frames] small pictures across [video] (the Editor's timeline), as one JPEG. False if not supported. */
    suspend fun filmstrip(video: Path, durationSeconds: Double, frames: Int, output: Path): Boolean = false

    /** The video's length in seconds (0 when unknown); used to know where each joined clip starts. */
    suspend fun durationOf(video: Path): Double = 0.0

    /** The sound of [video] from [startSeconds] to [endSeconds] as a 16 kHz mono WAV (what speech-to-text hears). */
    suspend fun audioClip(video: Path, startSeconds: Double, endSeconds: Double, output: Path) {
        throw VideoProcessingException("Cutting audio isn't supported here.")
    }

    /**
     * A cover picture for YouTube/Instagram: the frame at [atSeconds] with [text] on it, [width]×[height].
     * [look] is "bold", "clean" or "gaming".
     */
    suspend fun cover(video: Path, atSeconds: Double, text: String, look: String, width: Int, height: Int, workDir: Path, output: Path) {
        thumbnail(video, atSeconds, output)
    }
}
