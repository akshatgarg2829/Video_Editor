package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType

/**
 * How each edit type edits. This is where "YouTube", "Shorts", "Gaming" and "Podcast" become
 * different edits of the same footage.
 */
data class EditStyle(
    /** Pick the best moments (true) or keep everything worth keeping, tightened (false). */
    val highlightReel: Boolean,
    /** Longest pause kept between two words, in seconds. */
    val maxPause: Double,
    val captionStyle: CaptionStyle,
    val color: ColorLook,
    val music: MusicMood,
    /** Clean background noise from the voice (off for gameplay: it would eat the game sound). */
    val denoise: Boolean,
    /** Punch-in zoom on highlights (1.0 = none). */
    val peakZoom: Double,
    /** Every Nth sentence gets a gentle punch-in, so a talking head doesn't look static (0 = never). */
    val talkingZoomEvery: Int,
    /** A quick white flash when jumping to a different moment. */
    val flashTransitions: Boolean,
    /** Seconds kept before and after a highlight peak. */
    val preRoll: Double,
    val postRoll: Double,
    /** How much sudden sounds (gunfire, explosions, kill sounds) count towards a highlight. */
    val actionWeight: Double = 0.3,
    /** Words Whisper is less sure of than this are left out of captions and planning. */
    val minWordConfidence: Double = 0.25,
    /** A reel keeps only moments that stand out, even if that's shorter than the target. */
    val onlyStrongMoments: Boolean = false,
) {
    companion object {
        fun of(type: ProjectType, aspectRatio: AspectRatio): EditStyle = when (type) {
            ProjectType.YouTube -> EditStyle(
                highlightReel = false, maxPause = 0.5, captionStyle = CaptionStyle.Classic, color = ColorLook.Natural,
                music = MusicMood.Chill, denoise = true, peakZoom = 1.12, talkingZoomEvery = 4, flashTransitions = false,
                preRoll = 3.0, postRoll = 2.0,
            )
            ProjectType.Shorts -> EditStyle(
                highlightReel = true, maxPause = 0.25, captionStyle = CaptionStyle.Bold, color = ColorLook.Vivid,
                music = MusicMood.Energetic, denoise = true, peakZoom = 1.18, talkingZoomEvery = 3, flashTransitions = true,
                preRoll = 2.5, postRoll = 2.0,
            )
            ProjectType.Gaming -> EditStyle(
                highlightReel = true, maxPause = 0.4, captionStyle = CaptionStyle.Bold, color = ColorLook.Vivid,
                music = MusicMood.Energetic, denoise = false, peakZoom = 1.2, talkingZoomEvery = 0, flashTransitions = true,
                preRoll = 4.0, postRoll = 2.5,
                // Fights are what matter; game sound (agent voice lines, gunfire) fools speech-to-text easily.
                actionWeight = 1.0, minWordConfidence = 0.5, onlyStrongMoments = true,
            )
            ProjectType.Podcast -> EditStyle(
                highlightReel = false, maxPause = 0.6, captionStyle = CaptionStyle.Classic, color = ColorLook.Natural,
                music = MusicMood.Calm, denoise = true, peakZoom = 1.08, talkingZoomEvery = 5, flashTransitions = false,
                preRoll = 3.0, postRoll = 2.0,
            )
        }

        /** Gameplay in a vertical video is shown whole over a blurred copy, so the HUD isn't cropped off. */
        fun reframe(type: ProjectType, aspectRatio: AspectRatio, sourceWidth: Int, sourceHeight: Int): Reframe {
            val sourceLandscape = sourceWidth > sourceHeight
            return if (type == ProjectType.Gaming && aspectRatio != AspectRatio.Landscape && sourceLandscape) Reframe.FitBlur else Reframe.Fill
        }

        /** Output size for a shape and quality (both sides even, as H.264 needs). */
        fun outputSize(aspectRatio: AspectRatio, quality: OutputQuality): Pair<Int, Int> {
            val short = quality.shortSide
            val long = short * 16 / 9
            return when (aspectRatio) {
                AspectRatio.Landscape -> long to short
                AspectRatio.Portrait -> short to long
                AspectRatio.Square -> short to short
            }.let { (w, h) -> (w / 2 * 2) to (h / 2 * 2) }
        }
    }
}
