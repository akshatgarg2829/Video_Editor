package com.clipforge.server.engine

import com.clipforge.server.video.ProcessedVideo
import com.clipforge.server.video.ProcessingStep
import com.clipforge.server.video.VideoProcessor
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path

/**
 * Clipforge's AI edit engine. Three steps, each in its own class:
 *
 * 1. [MediaAnalyzer] measures the footage: loudness and motion every half second, silences,
 *    scene changes, and every spoken word with its timing (Whisper).
 * 2. A planner decides the edit: [EditPlanner] (built in, runs on this computer), or
 *    [ClaudePlanner] when an Anthropic API key is set, which reads the transcript and the prompt
 *    with a large language model and chooses the moments; the built-in planner is the fallback.
 * 3. [FfmpegRenderer] renders the plan: cuts, zooms, transitions, colour, clean sound, music,
 *    captions.
 *
 * Re-edits of the same footage (a suggestion applied, an export in another size) reuse the
 * measurements, so they skip straight to planning.
 */
class AiEditEngine(
    private val analyzer: MediaAnalyzer,
    private val renderer: FfmpegRenderer,
    private val planner: EditPlanner = EditPlanner(),
    private val smartPlanner: ClaudePlanner? = null,
) : VideoProcessor {
    private val log = LoggerFactory.getLogger(AiEditEngine::class.java)

    override suspend fun process(
        input: Path,
        output: Path,
        request: EditRequest,
        workDir: Path,
        cached: Analysis?,
        onProgress: suspend (ProcessingStep, Double) -> Unit,
    ): ProcessedVideo {
        val intent = PromptReader.read(request.brief)
        val language = intent.language ?: request.language.takeIf { it != "auto" }
        val analysis = cached ?: analyzer.analyze(input, workDir, language, request.removeFillers) { part, fraction ->
            when (part) {
                // Sound and motion first, then the pictures: half of "Analysing" each.
                ProcessingPart.Signals -> onProgress(ProcessingStep.Analysing, fraction * 0.5)
                ProcessingPart.Pictures -> onProgress(ProcessingStep.Analysing, 0.5 + fraction * 0.5)
                ProcessingPart.Speech -> onProgress(ProcessingStep.Transcribing, fraction)
            }
        }
        onProgress(ProcessingStep.Transcribing, 1.0)
        log.info(
            "Analysed {} s: {} words ({}), {} silences, {} scene cuts",
            analysis.info.duration.toInt(), analysis.words.size, analysis.language, analysis.silences.size, analysis.sceneCuts.size,
        )
        if (!analysis.scenes.isEmpty) {
            log.info(
                "Seen: {}; bad shots: {}",
                analysis.scenes.labelSeconds().take(8).joinToString { "${it.first} ${it.second.toInt()} s" }.ifEmpty { "nothing recognised" },
                com.clipforge.server.engine.vision.ShotQuality.badShots(analysis.scenes)
                    .joinToString { "%.1f–%.1f s %s".format(it.start, it.end, it.problem.words) }.ifEmpty { "none" },
            )
        }

        onProgress(ProcessingStep.Planning, 0.0)
        val decision = if (request.manual != null) {
            planner.manual(analysis, request, request.manual)
        } else {
            plan(analysis, request, intent)
        }
        log.info("Plan ({}): {} clips, {} s → {} s", decision.summary.planner, decision.plan.clips.size, analysis.info.duration.toInt(), decision.plan.outputSeconds.toInt())
        onProgress(ProcessingStep.Planning, 1.0)

        onProgress(ProcessingStep.Rendering, 0.0)
        val rendered = renderer.render(input, analysis.info, decision.plan, output, workDir) { onProgress(ProcessingStep.Rendering, it) }
        onProgress(ProcessingStep.Rendering, 1.0)

        val info = analyzer.probe(output)
        val words = planner.trusted(analysis, request).words
        val captions = if (words.isEmpty()) null else CaptionBuilder.transcript(decision.plan.captions, words, decision.plan.clips, analysis.language)
        val summary = if (decision.plan.captions.isNotEmpty() && !rendered.burnedCaptions) {
            decision.summary.copy(actions = decision.summary.actions.filterNot { it.startsWith("Burned in") } + "Captions are shown in the app (this FFmpeg can't draw them into the video).")
        } else {
            decision.summary
        }
        return ProcessedVideo(
            durationSeconds = info.duration.toInt(),
            sizeBytes = Files.size(output),
            captions = captions,
            burnedCaptions = rendered.burnedCaptions,
            summary = summary,
            thumbnailAt = decision.plan.thumbnailAt.coerceAtMost((info.duration - 0.2).coerceAtLeast(0.0)),
            analysis = analysis,
        )
    }

    private suspend fun plan(analysis: Analysis, original: EditRequest, intent: PromptIntent): EditDecision {
        // With Claude on, it reads the description (any phrasing); else the built-in word list does.
        val request = smartPlanner?.takeIf { original.brief.isNotBlank() && original.command == null }?.let { claude ->
            try {
                claude.readCommand(original.brief)?.let { original.copy(command = it) }
            } catch (e: Exception) {
                log.warn("Claude couldn't read the description, using the built-in reader: {}", e.message)
                null
            }
        } ?: original
        val local = planner.plan(analysis, request, intent)
        return smartPlanner?.let { claude ->
            try {
                val refined = claude.refine(analysis, request, intent, local, planner)
                refined.copy(summary = refined.summary.copy(timeline = refined.summary.timeline ?: EditTimeline.fromPlan(refined.plan)))
            } catch (e: Exception) {
                log.warn("Claude planner unavailable, using the built-in planner: {}", e.message)
                null
            }
        } ?: local
    }

    override suspend fun thumbnail(video: Path, atSeconds: Double, output: Path) = renderer.thumbnail(video, atSeconds, output)

    override suspend fun join(inputs: List<Path>, output: Path) = renderer.join(inputs, inputs.map { analyzer.probe(it) }, output)

    override suspend fun filmstrip(video: Path, durationSeconds: Double, frames: Int, output: Path): Boolean =
        renderer.filmstrip(video, durationSeconds, frames, output)

    override suspend fun audioClip(video: Path, startSeconds: Double, endSeconds: Double, output: Path) =
        renderer.audioClip(video, startSeconds, endSeconds, output)

    override suspend fun cover(video: Path, atSeconds: Double, text: String, look: String, width: Int, height: Int, workDir: Path, output: Path) =
        renderer.cover(video, atSeconds, text, look, width, height, workDir, output)
}
