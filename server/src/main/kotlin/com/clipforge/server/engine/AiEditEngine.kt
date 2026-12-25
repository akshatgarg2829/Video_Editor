package com.clipforge.server.engine

import com.clipforge.server.video.ExtraVideo
import com.clipforge.server.video.ProcessedVideo
import com.clipforge.server.video.ProcessingStep
import com.clipforge.server.video.VideoProcessingException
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
        val live = liveState()
        if (cached != null) {
            live?.footage(cached.info.duration)
            live?.seen(cached.scenes.labelSeconds(), cached.scenes.chunks.size)
            live?.log("Reusing the analysis of this footage from an earlier edit")
        }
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

        live?.log("Speech: ${analysis.words.size} words" + if (analysis.words.isNotEmpty()) " (${analysis.language})" else "")
        live?.badShots(com.clipforge.server.engine.vision.ShotQuality.badShots(analysis.scenes).map { LiveSpan(it.start, it.end, it.problem.words) })
        onProgress(ProcessingStep.Planning, 0.0)
        val read = if (request.manual != null) request else readDescription(request)
        // The app's "how many clips / how long" fields win over numbers in the description.
        val described = read.command ?: CommandReader.read(read.brief)
        val command = if ((request.shortsCount ?: 0) >= 2) {
            described.copy(shortsCount = request.shortsCount, shortSeconds = request.shortSeconds ?: described.shortSeconds)
        } else {
            described
        }
        if (live != null && request.manual == null) {
            val kind = planner.look(analysis, read, intent).kind
            val understood = command.describe().joinToString(", ").takeIf { it.isNotEmpty() }?.replaceFirstChar { it.uppercase() }
            live.understood(kind.kind.label, understood)
            live.log("Video type: ${kind.kind.label}" + (understood?.let { "; understood: $it" } ?: ""))
        }
        if (request.manual == null && command.isSeries) {
            return series(input, output, read, analysis, intent, command, workDir, onProgress)
        }
        val decision = when {
            request.manual != null -> planner.manual(analysis, request, request.manual)
            command.montage || request.montageStyle != null -> {
                // The app's choice wins; then the description; gameplay defaults to kills (with funny moments).
                val style = request.montageStyle ?: command.montageStyle
                    ?: if (request.type == com.clipforge.server.projects.ProjectType.Gaming || intent.game != null) MontageStyle.Mix else MontageStyle.Hype
                val order = request.montageOrder ?: when {
                    command.montageStory -> MontageOrder.Story
                    command.montageBestFirst -> MontageOrder.BestFirst
                    else -> MontageOrder.BuildUp
                }
                planner.planMontage(analysis, read, intent, style, order)
            }
            else -> plan(analysis, read, intent)
        }
        log.info("Plan ({}): {} clips, {} s → {} s", decision.summary.planner, decision.plan.clips.size, analysis.info.duration.toInt(), decision.plan.outputSeconds.toInt())
        onProgress(ProcessingStep.Planning, 1.0)

        live?.let { l ->
            val kept = decision.plan.clips.map { it.source }
            l.plan(kept.map { LiveSpan(it.start, it.end, "kept") }, gaps(kept, analysis.info.duration).map { LiveSpan(it.start, it.end, "cut") })
            l.log("Plan: ${Summarizer.clock(analysis.info.duration)} → ${Summarizer.clock(decision.plan.outputSeconds)} in ${kept.size} pieces")
            l.rendering("Rendering the edit (${decision.plan.width}×${decision.plan.height})")
            l.log("Rendering with FFmpeg")
        }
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

    /** With Claude on, it reads the description (any phrasing); else the built-in word list does (later). */
    private suspend fun readDescription(original: EditRequest): EditRequest =
        smartPlanner?.takeIf { original.brief.isNotBlank() && original.command == null }?.let { claude ->
            try {
                claude.readCommand(original.brief)?.let { original.copy(command = it) }
            } catch (e: Exception) {
                log.warn("Claude couldn't read the description, using the built-in reader: {}", e.message)
                null
            }
        } ?: original

    /**
     * "Make 10 Shorts of 10 s each": the best separate moments, each rendered as its own vertical
     * video from the one analysis. The first is the main output; the others come back as extras.
     */
    private suspend fun series(
        input: Path, output: Path, request: EditRequest, analysis: Analysis, intent: PromptIntent, command: EditCommand,
        workDir: Path, onProgress: suspend (ProcessingStep, Double) -> Unit,
    ): ProcessedVideo {
        val asked = command.shortsCount!!
        val seconds = (command.shortSeconds ?: intent.targetSeconds ?: DEFAULT_SHORT_SECONDS).toDouble()
        val decisions = planner.planSeries(analysis, request, intent, asked, seconds)
        if (decisions.isEmpty()) throw VideoProcessingException("Couldn't find any moments to make Shorts from.")
        log.info("Series: {} Shorts of {} s asked, {} made from {}", asked, seconds.toInt(), decisions.size, decisions.map { "%.1f s".format(it.plan.clips.first().source.start) })
        val live = liveState()
        live?.let { l ->
            val spans = decisions.mapIndexed { i, d -> LiveSpan(d.plan.clips.first().source.start, d.plan.clips.last().source.end, "Short ${i + 1}") }
            l.plan(emptyList(), emptyList(), spans)
            l.log("Picked ${decisions.size} moments for $asked Shorts: " + spans.joinToString { Summarizer.clock(it.start) })
        }
        onProgress(ProcessingStep.Planning, 1.0)

        onProgress(ProcessingStep.Rendering, 0.0)
        val files = decisions.mapIndexed { i, d ->
            val path = if (i == 0) output else workDir.resolve("short_${i + 1}.mp4")
            live?.rendering("Rendering Short ${i + 1} of ${decisions.size}")
            live?.log("Rendering Short ${i + 1} of ${decisions.size}")
            val rendered = renderer.render(input, analysis.info, d.plan, path, workDir) { f -> onProgress(ProcessingStep.Rendering, (i + f) / decisions.size) }
            Triple(path, analyzer.probe(path).duration, rendered.burnedCaptions)
        }
        onProgress(ProcessingStep.Rendering, 1.0)

        val first = decisions.first()
        val shorts = decisions.mapIndexed { i, d ->
            ShortClip(i + 1, d.summary.title, d.plan.clips.first().source.start, files[i].second)
        }
        val made = "Made ${decisions.size} Shorts of ${Summarizer.clock(seconds)} each from the best moments: " +
            shorts.joinToString { Summarizer.clock(it.sourceStart) } + "."
        val fewer = if (decisions.size < asked) listOf("Only found ${decisions.size} separate moments for the $asked Shorts asked.") else emptyList()
        val words = planner.trusted(analysis, request).words
        return ProcessedVideo(
            durationSeconds = files.first().second.toInt(),
            sizeBytes = Files.size(output),
            captions = if (words.isEmpty()) null else CaptionBuilder.transcript(first.plan.captions, words, first.plan.clips, analysis.language),
            burnedCaptions = files.first().third,
            summary = first.summary.copy(
                actions = listOf(made) + fewer + first.summary.actions.filterNot { it.startsWith("Cut ") },
                shorts = shorts,
            ),
            thumbnailAt = first.plan.thumbnailAt,
            analysis = analysis,
            extras = files.drop(1).map { (path, duration, _) -> ExtraVideo(path, duration.toInt(), Files.size(path)) },
        )
    }

    /** The parts of 0…[duration] not in [kept]. */
    private fun gaps(kept: List<com.clipforge.server.video.Segment>, duration: Double): List<com.clipforge.server.video.Segment> =
        EditPlanner.subtract(listOf(com.clipforge.server.video.Segment(0.0, duration)), kept).filter { it.length > 0.05 }

    private suspend fun plan(analysis: Analysis, request: EditRequest, intent: PromptIntent): EditDecision {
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

    override suspend fun durationOf(video: Path): Double = analyzer.probe(video).duration

    override suspend fun audioClip(video: Path, startSeconds: Double, endSeconds: Double, output: Path) =
        renderer.audioClip(video, startSeconds, endSeconds, output)

    override suspend fun cover(video: Path, atSeconds: Double, text: String, look: String, width: Int, height: Int, workDir: Path, output: Path) =
        renderer.cover(video, atSeconds, text, look, width, height, workDir, output)

    companion object {
        /** A Short's length when the request doesn't say ("make 5 shorts"). */
        const val DEFAULT_SHORT_SECONDS = 30
    }
}
