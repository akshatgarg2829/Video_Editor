package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import com.clipforge.server.video.EditPlan
import com.clipforge.server.video.Segment
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The engine's decision-maker: from what [MediaAnalyzer] measured and what the user asked for, it
 * decides what to keep, in what order, with which effects.
 *
 * How it works, in order:
 * 1. **Score every half second** of the footage. Loud moments, busy picture, someone talking,
 *    a sudden jump in volume (a shot, a shout), excited words ("let's go", "headshot", "bhai"),
 *    and words from the prompt all raise the score.
 * 2. **Split the footage into units**: spoken sentences, and the stretches between them.
 *    A unit with nobody talking, little sound and a still picture is *dead time*.
 * 3. **Choose**: a highlight reel (Shorts, Gaming, or "best moments" in the prompt) takes the
 *    best-scoring moments with a few seconds around each; the other types keep every unit that
 *    isn't dead time. If there's a target length, the weakest units go first.
 * 4. **Tighten**: cut "umm"s, stutters and long pauses between words.
 * 5. **Dress up**: punch-in zooms on the peaks, flashes between jumps, colour, music, captions.
 * 6. **Explain**: a summary of what was done, a title and tags, and suggestions for next time.
 */
class EditPlanner {

    fun plan(original: Analysis, request: EditRequest, intent: PromptIntent = PromptReader.read(request.brief)): EditDecision {
        val analysis = trusted(original, request)
        val context = context(analysis, request, intent)
        val style = context.style
        // 3. Choose what to keep.
        val allowed = context.cuts.allowed
        val kept: List<Segment> = if (allowed != null) {
            // "Only the parts with…": exactly those parts, wherever they are.
            allowed
        } else if (context.highlightMode) {
            pickHighlights(analysis, context.scores, context.units, style, context.target ?: analysis.info.duration.toInt(), intent)
        } else {
            val keep = context.units.filter { !it.dead || !request.removeSilences }.map { it.span }
            fitToTarget(keep, context.units, context.target, intent)
        }
        return finish(analysis, request, intent, kept, context)
    }

    /** What happened to the bad shots: what's left, and how many seconds of each problem went. */
    data class BadShotCut(
        val kept: List<Segment>,
        val removed: Map<com.clipforge.server.engine.vision.ShotProblem, Double> = emptyMap(),
        /** There were bad shots, but cutting them would have left too little, so they stayed. */
        val keptAnyway: Double = 0.0,
    )

    fun cutBadShots(kept: List<Segment>, analysis: Analysis): BadShotCut {
        val bad = com.clipforge.server.engine.vision.ShotQuality.badShots(analysis.scenes)
        if (bad.isEmpty() || kept.isEmpty()) return BadShotCut(kept)
        val overlaps = bad.associateWith { b -> kept.sumOf { s -> max(0.0, min(s.end, b.end) - max(s.start, b.start)) } }
            .filterValues { it > 0.05 }
        if (overlaps.isEmpty()) return BadShotCut(kept)
        val cuts = overlaps.keys.map { Segment(it.start, it.end) }
        // Scraps left between two bad shots (half a second of desk between two dark bits) go too.
        val left = subtract(kept, cuts).filterNot { piece ->
            piece.length < MIN_PIECE_NEXT_TO_BAD_SHOT && cuts.any { abs(it.end - piece.start) < 0.05 || abs(it.start - piece.end) < 0.05 }
        }
        val before = kept.sumOf { it.length }
        if (left.sumOf { it.length } < before * MIN_LEFT_AFTER_BAD_SHOTS) return BadShotCut(kept, keptAnyway = overlaps.values.sum())
        val removed = overlaps.entries.groupBy({ it.key.problem }, { it.value }).mapValues { it.value.sum() }
        return BadShotCut(left, removed)
    }

    /** What the choosing step worked with, so another planner can choose and reuse the rest. */
    data class Context(
        val scores: Scores,
        val units: List<Unit>,
        val highlightMode: Boolean,
        val target: Int?,
        val kind: KindGuess = KindGuess(VideoKind.Daily, 0.0, emptyList()),
        val skill: Skill = Skill(VideoKind.Daily, emptyMap(), ""),
        val style: EditStyle = EditStyle.of(ProjectType.YouTube, AspectRatio.Landscape),
        val command: EditCommand = EditCommand(),
        val cuts: CommandCuts = CommandCuts(),
    )

    /** What the footage is, which skill edits it, and the style that comes out of both. */
    data class Look(val kind: KindGuess, val skill: Skill, val style: EditStyle)

    fun look(analysis: Analysis, request: EditRequest, intent: PromptIntent = PromptReader.read(request.brief)): Look {
        val kind = VideoKindDetector.guess(analysis, request.type, intent)
        val skill = Skills.forKind(kind.kind)
        val base = EditStyle.of(request.type, request.aspectRatio)
        // The edit type decides the format: Shorts and Gaming are reels, Podcast keeps everything.
        // A skill picks "best moments or everything" only for a YouTube edit.
        val withSkill = skill.applyTo(base)
        val style = if (request.type == ProjectType.YouTube) withSkill else withSkill.copy(highlightReel = base.highlightReel)
        return Look(kind, skill, style)
    }

    fun context(original: Analysis, request: EditRequest, intent: PromptIntent): Context {
        val look = look(original, request, intent)
        val analysis = trusted(original, request)
        val style = look.style
        val command = request.command ?: CommandReader.read(request.brief)
        val cuts = commandCuts(analysis, command)
        val scores = score(analysis, intent, style.actionWeight)
        val units = units(analysis, scores, style, intent, request)
        // "Remove the boring parts" (and no length or "best moments") means: keep everything else.
        val justTrim = intent.cutDeadTime && !intent.highlights && intent.targetSeconds == null &&
            request.targetSeconds == null && request.type != ProjectType.Shorts
        val highlightMode = (style.highlightReel || intent.highlights) && !justTrim && cuts.allowed == null
        val duration = analysis.info.duration
        val chosenLength = request.targetSeconds
        val target = when {
            // A length written in the prompt ("make it 3 minutes") is always followed.
            intent.targetSeconds != null -> intent.targetSeconds
            // "Only the parts with…": as long as those parts are, no default length.
            cuts.allowed != null -> null
            // A highlight reel as long as the video is no highlight reel: a length picked in the
            // app that would keep most of the footage (10 minutes of a 4-minute match) falls back
            // to the usual reel length, so the best moments really are chosen.
            highlightMode && chosenLength != null && chosenLength >= duration * MAX_REEL_SHARE -> defaultTarget(request.type, duration, true)
            else -> chosenLength ?: defaultTarget(request.type, duration, highlightMode)
        }
        return Context(scores, units, highlightMode, target, look.kind, look.skill, style, command, cuts)
    }

    /** What the command cuts out ([mustCut]) or keeps ([allowed]), and notes for the summary. */
    data class CommandCuts(
        val mustCut: List<Segment> = emptyList(),
        /** "Keep only": the only parts that may stay. Null when the command doesn't say "only". */
        val allowed: List<Segment>? = null,
        /** How many separate parts, and how long, the command matched. */
        val parts: Int = 0,
        val seconds: Double = 0.0,
        val notes: List<String> = emptyList(),
    )

    /**
     * Finds every part of the video the command is about (all the pieces with a bike, all the
     * gunshots, every time a word is said), with a little time around each, merged.
     */
    fun commandCuts(analysis: Analysis, command: EditCommand): CommandCuts {
        if (command.action == CommandAction.None || command.targets.isEmpty()) return CommandCuts()
        val duration = analysis.info.duration
        val notes = mutableListOf<String>()
        val keepOnly = command.action == CommandAction.KeepOnly
        val found = mutableListOf<Segment>()
        for (t in command.targets) {
            val spans: List<Segment> = when (t.kind) {
                TargetKind.Object -> {
                    if (analysis.scenes.detector == null) {
                        notes += "Couldn't look for ${t.said}: object detection is off on the server (VISION_MODEL)."
                        emptyList()
                    } else {
                        analysis.scenes.spansWith(t.labels).map { Segment(it.start, it.endInclusive) }
                    }
                }
                TargetKind.Gunshot -> {
                    val step = analysis.bursts.step
                    merge(analysis.bursts.values.mapIndexedNotNull { i, v -> if (v > 0) Segment(i * step, (i + 1) * step) else null }, GUNSHOT_GAP)
                }
                TargetKind.Speech -> analysis.words.filter { it.bare in t.labels }.map { Segment(it.start, it.end) }
            }
            val before = command.before ?: when {
                !keepOnly -> REMOVE_MARGIN
                t.kind == TargetKind.Gunshot -> GUNSHOT_BEFORE
                t.kind == TargetKind.Speech -> SPEECH_MARGIN
                else -> OBJECT_MARGIN
            }
            val after = command.after ?: when {
                !keepOnly -> REMOVE_MARGIN
                t.kind == TargetKind.Gunshot -> GUNSHOT_AFTER
                t.kind == TargetKind.Speech -> SPEECH_MARGIN
                else -> OBJECT_MARGIN
            }
            if (spans.isEmpty() && !(t.kind == TargetKind.Object && analysis.scenes.detector == null)) {
                notes += "Didn't find any ${t.said} in the video."
            }
            found += spans.map { Segment(max(0.0, it.start - before), min(duration, it.end + after)) }
        }
        val parts = merge(found.sortedBy { it.start }, 0.05)
        if (parts.isEmpty()) {
            notes += if (keepOnly) "Made a normal edit instead of keeping only those parts." else "Nothing was removed for it."
            return CommandCuts(notes = notes)
        }
        val seconds = parts.sumOf { it.length }
        if (!keepOnly && seconds >= duration - MIN_LEFT_AFTER_REMOVE) {
            notes += "It's in practically the whole video: removing it would leave nothing, so it stayed."
            return CommandCuts(notes = notes)
        }
        return if (keepOnly) CommandCuts(allowed = parts, parts = parts.size, seconds = seconds, notes = notes)
        else CommandCuts(mustCut = parts, parts = parts.size, seconds = seconds, notes = notes)
    }

    /**
     * The words safe to use. Gameplay audio is full of things speech-to-text mistakes for words
     * (gunfire, agent voice lines, music), so for gaming only confident words that belong to real
     * talking are kept: a lone word with nothing said around it is dropped, and if hardly
     * anything is left there's no commentary at all, so no words (and no captions).
     */
    fun trusted(analysis: Analysis, request: EditRequest): Analysis {
        val style = look(analysis, request).style
        if (analysis.words.isEmpty() || style.minWordConfidence <= WhisperWordRecognizer.MIN_CONFIDENCE) return analysis
        val sure = analysis.words.filter { it.confidence >= style.minWordConfidence }
        val talking = sure.filterIndexed { i, w ->
            val before = sure.getOrNull(i - 1)
            val after = sure.getOrNull(i + 1)
            (before != null && w.start - before.end <= LONE_WORD_GAP) || (after != null && after.start - w.end <= LONE_WORD_GAP)
        }
        val words = if (talking.size < MIN_COMMENTARY_WORDS) emptyList() else talking
        return if (words.size == analysis.words.size) analysis else analysis.copy(words = words)
    }

    /** Steps 4–6 for any choice of moments (ours, or the Claude planner's). */
    fun finish(original: Analysis, request: EditRequest, intent: PromptIntent, chosen: List<Segment>, context: Context): EditDecision {
        val analysis = trusted(original, request)
        val info = analysis.info
        val style = context.style
        val command = context.command
        val scores = context.scores
        val units = context.units
        val highlightMode = context.highlightMode
        val target = context.target
        var kept = chosen

        // 4. Tighten inside what's kept.
        var fillersCut = 0
        var pausesCut = 0
        if (analysis.words.isNotEmpty()) {
            val tightened = tighten(kept, analysis.words, request.removeFillers, if (request.removeSilences) style.maxPause else Double.MAX_VALUE)
            kept = tightened.first
            fillersCut = tightened.second
            pausesCut = tightened.third
        }
        // Speech-to-text can miss a word right after a pause; the sound itself can't. Never cut into it.
        kept = snapToSound(kept, analysis.silences, info.duration)
        // Bad shots (too dark, blurry, turned sideways) go, unless that would leave too little.
        val bad = if (context.skill.cutBadShots) cutBadShots(kept, analysis) else BadShotCut(kept)
        kept = bad.kept
        // The description's command, last, so nothing above brings the cut parts back.
        if (context.cuts.mustCut.isNotEmpty()) kept = subtract(kept, context.cuts.mustCut)
        context.cuts.allowed?.let { allowed ->
            kept = intersect(kept, allowed).ifEmpty { allowed }
        }
        if (context.cuts.mustCut.isNotEmpty() || context.cuts.allowed != null) kept = kept.filter { it.length >= MIN_PIECE_AFTER_COMMAND }
        kept = merge(kept, 0.08).filter { it.length >= EditPlan.MIN_SEGMENT_SECONDS }
        if (kept.isEmpty()) kept = listOf(Segment(0.0, info.duration))
        kept = EditPlan.limitCount(kept, EditPlan.MAX_SEGMENTS - 20)
        if (target != null) kept = EditPlan.limitLength(kept, target)

        // 5. Effects.
        val zoomsOn = intent.zooms ?: request.hypeFx
        val clips = dressUp(kept, analysis, scores, style, zoomsOn)

        val (width, height) = EditStyle.outputSize(request.aspectRatio, request.quality)
        val wantCaptions = intent.captions ?: request.captions
        val captionStyle = when {
            !wantCaptions -> CaptionStyle.None
            request.captionStyle != CaptionStyle.Auto -> request.captionStyle
            else -> style.captionStyle
        }
        val captions = if (captionStyle == CaptionStyle.None) emptyList() else CaptionBuilder.chunks(analysis.words, clips, captionStyle)
        val musicOn = intent.music ?: (request.music && !context.skill.musicOff)
        val music = if (musicOn) moodFor(style, intent) else null
        val mute = command.muteSource && info.hasAudio
        val color = when {
            intent.color != null -> intent.color
            request.colorGrade -> style.color
            else -> null
        }
        val plan = RenderPlan(
            clips = clips,
            width = width,
            height = height,
            fps = request.fps,
            reframe = EditStyle.reframe(request.type, request.aspectRatio, info.width, info.height),
            color = color,
            denoise = (request.cleanAudio || command.denoise) && (style.denoise || command.denoise) && info.hasAudio && !mute,
            levelLoudness = request.cleanAudio && info.hasAudio && (!mute || music != null),
            music = music,
            muteSource = mute,
            // Gameplay is loud all the time: quieter music that only ducks for the loudest moments.
            musicGain = if (request.type == ProjectType.Gaming) 0.2 else 0.3,
            duckThreshold = if (request.type == ProjectType.Gaming) 0.25 else 0.03,
            captions = captions,
            captionStyle = captionStyle,
            thumbnailAt = bestMomentInOutput(clips, scores),
        )
        val summary = Summarizer.summarize(analysis, request, intent, plan, scores, units, fillersCut, pausesCut, highlightMode, bad, context)
        return EditDecision(plan, summary.copy(timeline = EditTimeline.fromPlan(plan)))
    }

    /**
     * A hand-made edit from the Editor: the user's clips, speeds, caption changes, text and music,
     * rendered with the same look (size, framing, colour, clean sound) the AI edit had.
     */
    fun manual(original: Analysis, request: EditRequest, timeline: EditTimeline): EditDecision {
        val analysis = trusted(original, request)
        val info = analysis.info
        val style = look(original, request).style
        val clips = timeline.clips.mapNotNull { c ->
            val start = c.start.coerceIn(0.0, info.duration)
            val end = c.end.coerceIn(0.0, info.duration)
            if (end - start < 0.1) null else PlannedClip(Segment(start, end), c.zoom.coerceIn(1.0, 1.6), c.flash, c.speed.coerceIn(0.25, 4.0))
        }.ifEmpty { listOf(PlannedClip(Segment(0.0, info.duration))) }
        val (width, height) = EditStyle.outputSize(request.aspectRatio, request.quality)
        val captionStyle = when (timeline.captionStyle) {
            CaptionStyle.Auto -> style.captionStyle
            else -> timeline.captionStyle
        }
        val words = CaptionEdits.apply(analysis.words, timeline.captionEdits)
        val captions = if (captionStyle == CaptionStyle.None) emptyList() else CaptionBuilder.chunks(words, clips, captionStyle)
        val outputSeconds = clips.sumOf { it.outputLength }
        val overlays = timeline.overlays
            .map { it.copy(text = it.text.trim().take(120), start = it.start.coerceIn(0.0, outputSeconds), end = it.end.coerceIn(0.0, outputSeconds)) }
            .filter { it.text.isNotEmpty() && it.end > it.start }
        val music = timeline.music.musicMood
        val scores = score(analysis, PromptReader.read(request.brief), style.actionWeight)
        val plan = RenderPlan(
            clips = clips,
            width = width,
            height = height,
            fps = request.fps,
            reframe = EditStyle.reframe(request.type, request.aspectRatio, info.width, info.height),
            color = if (request.colorGrade) style.color else null,
            denoise = request.cleanAudio && style.denoise && info.hasAudio,
            levelLoudness = request.cleanAudio && info.hasAudio,
            music = music,
            musicGain = timeline.music.volume.coerceIn(0.0, 1.0),
            duckThreshold = if (request.type == ProjectType.Gaming) 0.25 else 0.03,
            captions = captions,
            captionStyle = captionStyle,
            thumbnailAt = bestMomentInOutput(clips, scores),
            captionLook = timeline.captionLook.validated(),
            overlays = overlays,
            musicStart = timeline.music.start.coerceIn(0.0, outputSeconds),
        )
        val base = request.base ?: EditSummary.Empty
        val actions = buildList {
            add("Edited by hand: ${clips.size} clip${if (clips.size == 1) "" else "s"}, ${Summarizer.clock(outputSeconds)} long")
            val speeds = clips.count { it.speed != 1.0 }
            if (speeds > 0) add("Changed the speed of $speeds clip${if (speeds == 1) "" else "s"}")
            if (timeline.captionEdits.isNotEmpty()) add("Corrected ${timeline.captionEdits.size} caption line${if (timeline.captionEdits.size == 1) "" else "s"}")
            if (overlays.isNotEmpty()) add("Added ${overlays.size} text item${if (overlays.size == 1) "" else "s"}")
            if (music != null) add("Music: ${music.label}, ${(timeline.music.volume * 100).roundToInt()}% volume")
            if (captions.isNotEmpty()) add("Burned in ${captions.size} captions")
        }
        val summary = base.copy(
            actions = actions,
            highlights = emptyList(),
            suggestions = emptyList(),
            sourceSeconds = info.duration,
            outputSeconds = outputSeconds,
            planner = "manual",
            timeline = timeline.copy(clips = clips.map { TimelineClip(it.source.start, it.source.end, it.speed, it.zoom, it.flash) }, overlays = overlays, captionLook = plan.captionLook),
        )
        return EditDecision(plan, summary)
    }

    // ------------------------------------------------------------------ 1. scoring

    /** Score per half second, with the parts it's made of (for explanations and tests). */
    data class Scores(val step: Double, val total: List<Double>, val peaks: List<Int>, val hype: List<Double>)

    fun score(analysis: Analysis, intent: PromptIntent, actionWeight: Double = 0.3): Scores {
        val step = analysis.loudness.step.takeIf { analysis.loudness.values.isNotEmpty() } ?: MediaAnalyzer.STEP_SECONDS
        val n = max(1, (analysis.info.duration / step).toInt() + 1)
        val loud = DoubleArray(n) { analysis.loudness.values.getOrElse(it) { -60.0 } }
        val motion = DoubleArray(n) { analysis.motion.values.getOrElse(it) { 0.0 } }

        val audible = loud.filter { it > -50 }
        val medianLoud = if (audible.isEmpty()) -30.0 else audible.sorted()[audible.size / 2]
        val sortedMotion = motion.sorted()
        val p90Motion = max(0.02, sortedMotion[(sortedMotion.size * 0.9).toInt().coerceAtMost(sortedMotion.size - 1)])

        val speech = DoubleArray(n)
        for (w in analysis.words) {
            for (i in (w.start / step).toInt()..(w.end / step).toInt()) if (i in 0 until n) speech[i] = 1.0
        }

        // Excited words and words the prompt asked for, spread over a couple of seconds around them.
        val hype = DoubleArray(n)
        val bareWords = analysis.words.map { it.bare }
        analysis.words.forEachIndexed { i, w ->
            val pair = if (i + 1 < bareWords.size) bareWords[i] + " " + bareWords[i + 1] else ""
            var bonus = 0.0
            if (bareWords[i] in HYPE_WORDS || pair in HYPE_PHRASES || w.text.contains('!')) bonus += 1.0
            if (bareWords[i] in intent.focusWords) bonus += 1.5
            if (bonus > 0) spread(hype, ((w.start - 2.0) / step).toInt(), ((w.end + 1.0) / step).toInt(), bonus)
        }

        // Action: sudden sounds (gunshots, explosions, a kill sound) over the 2 s around each
        // moment. A fight is a dense run of them; a lone footstep isn't.
        val bursts = DoubleArray(n) { analysis.bursts.values.getOrElse(it) { 0.0 } }
        val window = (2.0 / step).toInt()
        val density = DoubleArray(n) { i -> (max(0, i - window)..min(n - 1, i + window)).sumOf { bursts[it] } }
        val busy = density.filter { it > 0 }.sorted()
        val p90Density = if (busy.isEmpty()) 1.0 else max(2.0, busy[(busy.size * 0.9).toInt().coerceAtMost(busy.size - 1)])

        val total = DoubleArray(n)
        val peaks = mutableListOf<Int>()
        for (i in 0 until n) {
            val l = ((loud[i] - medianLoud) / 12.0).coerceIn(-1.0, 1.5)
            val m = (motion[i] / p90Motion).coerceIn(0.0, 1.5)
            // A sudden jump in volume against the seconds around it: a shot, an explosion, a shout.
            val around = (max(0, i - 6)..min(n - 1, i + 6)).map { loud[it] }.sorted()
            val localMedian = around[around.size / 2]
            val isPeak = loud[i] > -45 && loud[i] - localMedian >= 6.0
            if (isPeak) peaks += i
            val action = (density[i] / p90Density).coerceIn(0.0, 1.5)
            total[i] = 0.45 * l + 0.35 * m + 0.3 * speech[i] + (if (isPeak) 1.0 else 0.0) + hype[i] + actionWeight * action
        }
        // Smooth over ±1 s so one loud frame doesn't beat a whole exciting stretch.
        val smooth = total.indices.map { i -> (max(0, i - 2)..min(n - 1, i + 2)).map { total[it] }.average() }
        return Scores(step, smooth, peaks, hype.toList())
    }

    private fun spread(into: DoubleArray, from: Int, to: Int, amount: Double) {
        for (i in from..to) if (i in into.indices) into[i] = max(into[i], amount)
    }

    // ------------------------------------------------------------------ 2. units

    /** A sentence, or a stretch with nobody talking. */
    data class Unit(val span: Segment, val speech: Boolean, val dead: Boolean, val score: Double, val text: String = "")

    fun units(analysis: Analysis, scores: Scores, style: EditStyle, intent: PromptIntent, request: EditRequest): List<Unit> {
        val duration = analysis.info.duration
        val sentences = sentences(analysis.words)
        val result = mutableListOf<Unit>()
        var position = 0.0
        val silent = analysis.silences
        fun meanScore(s: Segment) = scoreBetween(scores, s.start, s.end)

        fun addGap(from: Double, to: Double) {
            if (to - from < 0.05) return
            // Split long gaps at scene cuts and every few seconds, so a reel can take part of one.
            val bounds = mutableListOf(from)
            analysis.sceneCuts.filter { it > from + 1 && it < to - 1 }.forEach { bounds += it }
            bounds += to
            val pieces = mutableListOf<Segment>()
            for (k in 0 until bounds.size - 1) {
                var a = bounds[k]
                val b = bounds[k + 1]
                while (b - a > 6.0) { pieces += Segment(a, a + 4.0); a += 4.0 }
                pieces += Segment(a, b)
            }
            for (p in pieces) {
                val loudness = analysis.loudness.mean(p.start, p.end)
                val motion = analysis.motion.mean(p.start, p.end)
                val quiet = silent.any { it.start <= p.start + 0.1 && it.end >= p.end - 0.1 } || loudness < EditPlan.SILENCE_THRESHOLD_DB
                val still = motion < 0.02
                val dead = when (request.type) {
                    // Gameplay is never silent: dead time there is a still picture with flat sound (menus, loading, waiting).
                    ProjectType.Gaming -> (still && (quiet || analysis.loudness.mean(p.start, p.end) < medianLoudness(analysis) - 6)) ||
                        (intent.cutDeadTime && still)
                    else -> quiet || (intent.cutDeadTime && still && p.length > 2)
                }
                result += Unit(p, speech = false, dead = dead, score = meanScore(p))
            }
        }

        for (s in sentences) {
            val start = max(position, s.first().start - 0.12)
            val end = min(duration, s.last().end + 0.18)
            addGap(position, start)
            val span = Segment(start, end)
            result += Unit(span, speech = true, dead = false, score = meanScore(span), text = s.joinToString(" ") { it.text.trim() })
            position = end
        }
        addGap(position, duration)
        return result
    }

    private fun medianLoudness(analysis: Analysis): Double {
        val v = analysis.loudness.values.filter { it > -50 }.sorted()
        return if (v.isEmpty()) -30.0 else v[v.size / 2]
    }

    /** Words grouped into sentences: a new one after a full stop or a pause of 0.8 s. */
    fun sentences(words: List<Word>): List<List<Word>> {
        val result = mutableListOf<MutableList<Word>>()
        for (w in words) {
            val last = result.lastOrNull()?.lastOrNull()
            val newSentence = last == null || w.start - last.end > 0.8 || last.text.trimEnd().endsWith('.') ||
                last.text.trimEnd().endsWith('?') || last.text.trimEnd().endsWith('!') || last.text.trimEnd().endsWith('।') ||
                (result.last().size >= 25)
            if (newSentence) result += mutableListOf(w) else result.last() += w
        }
        return result
    }

    private fun scoreBetween(scores: Scores, from: Double, to: Double): Double {
        val a = (from / scores.step).toInt().coerceIn(0, scores.total.size - 1)
        val b = (to / scores.step).toInt().coerceIn(a, scores.total.size - 1)
        return scores.total.subList(a, b + 1).average()
    }

    // ------------------------------------------------------------------ 3. choosing

    private fun defaultTarget(type: ProjectType, duration: Double, highlights: Boolean): Int? = when {
        type == ProjectType.Shorts -> min(60, max(15, (duration * 0.35).toInt()))
        // At least 30 s, but never most of a short video (a 12 s clip makes a 6 s reel, not 12 s).
        highlights -> (duration * 0.3).toInt().coerceIn(min(30, max(1, (duration * 0.5).toInt())), 600)
        else -> null
    }

    /**
     * Best moments first: take the highest-scoring half second not yet used, keep a few seconds
     * before (the build-up) and after (the reaction), stretch to whole sentences so nobody is cut
     * off mid-word, and repeat until the target length is reached. Then put them back in order.
     */
    /**
     * "Make 10 Shorts of 10 s each": the [count] best moments of the whole footage, as separate
     * vertical videos, best first. Each is one continuous stretch of [seconds] (a fight with its
     * build-up and reaction isn't chopped up), no two overlap, and dead time or bad shots count
     * against a stretch. With fewer good moments than asked, fewer Shorts are made.
     */
    fun planSeries(original: Analysis, request: EditRequest, intent: PromptIntent, count: Int, seconds: Double): List<EditDecision> {
        val vertical = request.copy(
            aspectRatio = if (request.aspectRatio == AspectRatio.Landscape) AspectRatio.Portrait else request.aspectRatio,
            targetSeconds = null,
        )
        val analysis = trusted(original, vertical)
        val base = context(analysis, vertical, intent)
        val length = min(seconds, analysis.info.duration)
        val context = base.copy(highlightMode = false, target = length.roundToInt().coerceAtLeast(1))
        val moments = pickMoments(analysis, base.scores, base.units, count, length)
        return moments.mapIndexed { i, window ->
            val decision = finish(analysis, vertical, intent, listOf(window), context)
            decision.copy(summary = decision.summary.copy(title = "Short ${i + 1}: ${decision.summary.title}".take(100)))
        }
    }

    /**
     * A montage (a "frag movie"): many short plays, one around each strong moment, cut so every
     * cut lands on a beat of the music, with slow motion on the best plays and a build-up that ends
     * on the best one, or another [order]. [style] says what the plays are: kill shots, funny
     * moments, hype moments or a mix (see [MomentFinder]). Several clips: each clip gives at least its own
     * best play, and no play runs across the edge of a clip. The music leads; the game sound
     * stays under it, so gunshots still punch through.
     */
    fun planMontage(
        original: Analysis,
        request: EditRequest,
        intent: PromptIntent,
        style: MontageStyle = MontageStyle.Hype,
        order: MontageOrder = MontageOrder.BuildUp,
    ): EditDecision {
        val analysis = trusted(original, request)
        val context = context(analysis, request, intent).copy(highlightMode = true)
        val look = context.style
        val info = analysis.info
        val duration = info.duration
        val scores = context.scores
        val music = if (intent.music == false) null else intent.musicMood ?: MusicMood.Energetic
        // Without music the plays still keep a steady rhythm, on the same grid.
        val beat = 60.0 / MusicSynth.bpm(music ?: MusicMood.Energetic)
        val pace = when (intent.fastPace) { true -> -1; false -> 2; null -> 0 }

        // The clips' edges (one clip: the whole video).
        val starts = request.clipStarts.filter { it < duration - 0.5 }.ifEmpty { listOf(0.0) }.sorted()
        val clips = starts.mapIndexed { i, s -> Segment(s, starts.getOrNull(i + 1) ?: duration) }
        val avoid = context.units.filter { it.dead }.map { it.span } +
            com.clipforge.server.engine.vision.ShotQuality.badShots(analysis.scenes).map { Segment(it.start, it.end) }
        fun usable(m: Moment) = m.at < duration && avoid.none { m.at >= it.start && m.at < it.end }

        // The moments this kind of montage is made of; if there are none, a hype montage instead.
        fun find(s: MontageStyle): List<Moment> = when (s) {
            MontageStyle.Kills -> MomentFinder.kills(analysis)
            MontageStyle.Funny -> MomentFinder.funny(analysis)
            MontageStyle.Hype -> MomentFinder.hype(scores, duration)
            MontageStyle.Mix -> MomentFinder.kills(analysis) + MomentFinder.funny(analysis)
        }.filter(::usable)
        var used = style
        var moments = find(style)
        var note: String? = null
        if (style == MontageStyle.Mix && moments.none { it.kind == MomentKind.Kill }) {
            used = MontageStyle.Funny; moments = moments.filter { it.kind == MomentKind.Funny }
            note = "No gunfights were heard, so the montage is made of funny moments."
        }
        if (moments.isEmpty() && used != MontageStyle.Hype) {
            note = when (used) {
                MontageStyle.Kills -> "No gunfights were heard, so this is a hype montage of the loudest moments instead."
                else -> "No laughs or reactions were heard, so this is a hype montage of the loudest moments instead."
            }
            used = MontageStyle.Hype; moments = find(MontageStyle.Hype)
        }

        fun beats(m: Moment) = when (m.kind) {
            MomentKind.Kill -> 6 + pace
            MomentKind.Hype -> 5 + pace
            MomentKind.Funny -> kotlin.math.ceil((m.to - m.from) / beat).toInt().coerceIn(6, 12)
        }.coerceAtLeast(3)
        fun window(m: Moment): Segment? {
            val clip = clips.firstOrNull { m.at >= it.start && m.at < it.end } ?: return null
            val want = beats(m) * beat
            val length = if (clip.length >= want) want else (kotlin.math.floor(clip.length / beat) * beat).takeIf { it >= 2 * beat } ?: return null
            var a = when (m.kind) {
                MomentKind.Kill -> m.at - 0.7 * length // the shots before, the enemy going down after
                MomentKind.Funny -> min(m.from - 0.2, m.at - 0.5) // from the start of the sentence: the setup
                MomentKind.Hype -> m.at - 0.45 * length
            }
            a = a.coerceIn(clip.start, clip.end - length)
            return Segment(a, a + length)
        }

        val target = intent.targetSeconds?.toDouble()
            ?: request.targetSeconds?.toDouble()?.takeIf { it < duration * 0.6 }
            ?: (duration * 0.25).coerceIn(min(15.0, duration), 90.0)
        val typical = moments.map { beats(it) * beat }.average().takeIf { !it.isNaN() } ?: (5 * beat)
        val count = max(clips.size, (target / typical).roundToInt()).coerceIn(1, MAX_MONTAGE_PLAYS)
        val chosen = mutableListOf<Pair<Segment, Moment>>()
        fun take(m: Moment): Boolean {
            if (chosen.size >= count) return false
            val w = window(m) ?: return false
            if (chosen.any { (c, _) -> w.start < c.end + 0.5 && w.end > c.start - 0.5 }) return false
            chosen += w to m
            return true
        }
        val ranked = moments.sortedByDescending { it.strength }
        // Every clip's own best moment first, then the strongest of the rest.
        for (clip in clips) ranked.firstOrNull { it.at >= clip.start && it.at < clip.end && take(it) }
        if (used == MontageStyle.Mix) {
            // Mostly kills, about one funny moment for every two kills.
            val kills = ranked.filter { it.kind == MomentKind.Kill }.toMutableList()
            val funny = ranked.filter { it.kind == MomentKind.Funny }.toMutableList()
            while (chosen.size < count && (kills.isNotEmpty() || funny.isNotEmpty())) {
                val k = chosen.count { it.second.kind == MomentKind.Kill }
                val f = chosen.size - k
                val next = if (funny.isNotEmpty() && (kills.isEmpty() || f * 2 < k)) funny.removeAt(0) else kills.removeAt(0)
                take(next)
            }
        } else {
            for (m in ranked) { if (chosen.size >= count) break; take(m) }
        }
        if (chosen.isEmpty()) return plan(original, request, intent)
        // A mix that found no funny moments is a kill montage (and the other way round).
        if (used == MontageStyle.Mix && chosen.none { it.second.kind == MomentKind.Funny }) used = MontageStyle.Kills
        if (used == MontageStyle.Mix && chosen.none { it.second.kind == MomentKind.Kill }) used = MontageStyle.Funny

        fun arrange(list: List<Pair<Segment, Moment>>) = when (order) {
            MontageOrder.Story -> list.sortedBy { it.second.at }
            MontageOrder.BestFirst -> list.sortedByDescending { it.second.strength }
            MontageOrder.BuildUp -> list.sortedBy { it.second.strength }
        }
        val ordered = if (used == MontageStyle.Mix && order != MontageOrder.Story) {
            // A pattern: kill, kill, funny, kill, kill, funny… with the kills in the chosen order
            // (so a build-up still ends on the best kill).
            val k = ArrayDeque(arrange(chosen.filter { it.second.kind == MomentKind.Kill }))
            val f = ArrayDeque(arrange(chosen.filter { it.second.kind == MomentKind.Funny }))
            buildList {
                while (k.isNotEmpty() || f.isNotEmpty()) {
                    repeat(2) { if (k.size > 1 || (k.isNotEmpty() && f.isEmpty())) add(k.removeFirst()) }
                    if (f.isNotEmpty()) add(f.removeFirst())
                    if (k.size == 1 && f.isEmpty()) add(k.removeFirst())
                }
            }
        } else {
            arrange(chosen)
        }
        // Slow motion on the best kills or hype plays (never on a joke: it would kill the timing).
        val slowMo = chosen.filter { it.second.kind != MomentKind.Funny }.sortedByDescending { it.second.strength }
            .take(max(1, min(3, chosen.size / 5))).map { it.second }.toSet()
        val planned = mutableListOf<PlannedClip>()
        ordered.forEachIndexed { n, (w, m) ->
            val t = m.at
            val flash = n > 0
            if (m in slowMo && w.length >= 3 * beat) {
                // Half speed for the moment itself; the play is shortened so it still lasts whole beats
                // (half speed doubles the slow part). It's shortened on the side away from the moment,
                // so a kill late in its play keeps the enemy going down.
                val slow = min(SLOW_MO_SECONDS, w.length / 3)
                val late = t - w.start > w.length / 2
                val from = if (late) w.start + slow else w.start
                val end = if (late) w.end else w.end - slow
                val s0 = (t - slow / 2).coerceIn(from + 0.1, end - slow - 0.1)
                planned += PlannedClip(Segment(from, s0), flash = flash)
                planned += PlannedClip(Segment(s0, s0 + slow), zoom = look.peakZoom, speed = 0.5)
                planned += PlannedClip(Segment(s0 + slow, end))
            } else {
                planned += PlannedClip(w, zoom = if (m.kind != MomentKind.Funny && n % 3 == 2) 1.06 else 1.0, flash = flash)
            }
        }
        val (width, height) = EditStyle.outputSize(request.aspectRatio, request.quality)
        val wantCaptions = intent.captions == true
        val captionStyle = if (wantCaptions) look.captionStyle else CaptionStyle.None
        val plan = RenderPlan(
            clips = planned,
            width = width,
            height = height,
            fps = request.fps,
            reframe = EditStyle.reframe(request.type, request.aspectRatio, info.width, info.height),
            color = intent.color ?: if (request.colorGrade) look.color else null,
            denoise = false,
            levelLoudness = request.cleanAudio,
            music = music,
            // The music leads; the game sound sits under it, so gunshots still come through.
            musicGain = 0.8,
            duckThreshold = 1.0,
            sourceGain = if (music != null) MONTAGE_SOURCE_GAIN else 1.0,
            captions = if (wantCaptions) CaptionBuilder.chunks(analysis.words, planned, captionStyle) else emptyList(),
            captionStyle = captionStyle,
            thumbnailAt = bestMomentInOutput(planned, scores),
        )
        val summary = Summarizer.summarize(analysis, request, intent, plan, scores, context.units, 0, 0, true, BadShotCut(emptyList()), context)
        val bpm = MusicSynth.bpm(music ?: MusicMood.Energetic).roundToInt()
        fun many(n: Int, one: String, more: String) = "$n ${if (n == 1) one else more}"
        val kills = chosen.count { it.second.kind == MomentKind.Kill }
        val funny = chosen.count { it.second.kind == MomentKind.Funny }
        val what = when (used) {
            MontageStyle.Kills -> many(kills, "kill", "kills")
            MontageStyle.Funny -> many(funny, "funny moment", "funny moments")
            MontageStyle.Mix -> many(kills, "kill", "kills") + " and " + many(funny, "funny moment", "funny moments")
            MontageStyle.Hype -> many(chosen.size, "play", "plays")
        }
        val unit = when (used) { MontageStyle.Kills, MontageStyle.Mix -> "kill"; MontageStyle.Funny -> "moment"; MontageStyle.Hype -> "play" }
        val line = "Montage of ${used.label}: $what" + (if (clips.size > 1) " from ${clips.size} clips" else "") +
            (if (music != null) ", cut on the beat ($bpm BPM)" else ", cut to a steady rhythm") +
            (if (slowMo.isNotEmpty()) ", slow motion on ${many(slowMo.size, unit, unit + "s")}" else "") + ", " +
            when (order) {
                MontageOrder.BestFirst -> "opening with the best $unit."
                MontageOrder.Story -> "in the order they happened."
                MontageOrder.BuildUp -> "ending on the best $unit."
            }
        val actions = summary.actions.toMutableList()
        actions.add(actions.indexOfFirst { it.startsWith("Video type") || it.startsWith("Understood") }.let { if (it < 0) 0 else it + 1 }.coerceAtMost(actions.size).let { idx ->
            // After the type and understood lines.
            var k = idx
            while (k < actions.size && actions[k].startsWith("Understood")) k++
            k
        }, line)
        note?.let { actions.add(actions.indexOf(line) + 1, it) }
        return EditDecision(plan, summary.copy(actions = actions.filterNot { it.startsWith("Picked the") }, timeline = EditTimeline.fromPlan(plan)))
    }

    /** The best non-overlapping stretches of [length] seconds, best first. */
    fun pickMoments(analysis: Analysis, scores: Scores, units: List<Unit>, count: Int, length: Double): List<Segment> {
        val duration = analysis.info.duration
        val step = scores.step
        val n = scores.total.size
        if (n == 0 || duration <= 0) return emptyList()
        val span = max(1, (length / step).roundToInt())
        val prefix = DoubleArray(n + 1).also { p -> for (i in 0 until n) p[i + 1] = p[i] + scores.total[i] }
        val dead = units.filter { it.dead }.map { it.span } +
            com.clipforge.server.engine.vision.ShotQuality.badShots(analysis.scenes).map { Segment(it.start, it.end) }
        fun badShare(a: Double, b: Double) = dead.sumOf { max(0.0, min(b, it.end) - max(a, it.start)) } / (b - a)
        val candidates = (0..max(0, n - span)).map { k ->
            val a = k * step
            val b = min(duration, a + length)
            val mean = (prefix[min(n, k + span)] - prefix[k]) / span
            Triple(Segment(a, b), mean - 1.5 * badShare(a, b), k)
        }.sortedByDescending { it.second }
        val chosen = mutableListOf<Segment>()
        for ((window, _, _) in candidates) {
            if (chosen.size >= count) break
            // Separate moments: at least a second apart.
            if (chosen.any { window.start < it.end + 1.0 && window.end > it.start - 1.0 }) continue
            chosen += window
        }
        return chosen
    }

    fun pickHighlights(analysis: Analysis, scores: Scores, units: List<Unit>, style: EditStyle, target: Int, intent: PromptIntent): List<Segment> {
        val duration = analysis.info.duration
        if (duration <= target + 1) {
            return units.filter { !it.dead }.map { it.span }.ifEmpty { listOf(Segment(0.0, duration)) }
        }
        val chosen = mutableListOf<Segment>()
        if (intent.keepIntro) chosen += Segment(0.0, min(5.0, duration))
        val order = scores.total.indices.sortedByDescending { scores.total[it] }
        val speechUnits = units.filter { it.speech }
        val deadUnits = units.filter { it.dead }
        var total = chosen.sumOf { it.length }
        val pre = if (intent.fastPace == true) style.preRoll * 0.7 else style.preRoll
        val post = if (intent.fastPace == true) style.postRoll * 0.7 else style.postRoll
        // Gameplay: a moment must stand out from the rest of the match (a fight, a shout), or
        // the reel fills up with walking around. Below the minimum length anything goes.
        val sorted = scores.total.sorted()
        val median = sorted[sorted.size / 2]
        val high = sorted[(sorted.size * 0.95).toInt().coerceAtMost(sorted.size - 1)]
        val strong = median + STRONG_MOMENT_SHARE * (high - median)
        val minimum = min(target.toDouble(), MIN_REEL_SECONDS)
        for (i in order) {
            if (total >= target) break
            // ("make it 3 minutes" in the prompt fills the 3 minutes.)
            if (style.onlyStrongMoments && intent.targetSeconds == null && total >= minimum && scores.total[i] < strong) break
            val t = i * scores.step
            if (chosen.any { t >= it.start - 0.5 && t <= it.end + 0.5 }) continue
            if (deadUnits.any { t >= it.span.start && t < it.span.end }) continue
            var a = max(0.0, t - pre)
            var b = min(duration, t + post)
            // Whole sentences only.
            for (u in speechUnits) {
                if (u.span.end > a && u.span.start < a) a = u.span.start
                if (u.span.start < b && u.span.end > b) b = u.span.end
            }
            if (b - a > 15.0) { a = max(a, t - 7.0); b = min(b, t + 8.0) }
            val clip = Segment(a, b)
            chosen += clip
            total = subtract(merge(chosen.sortedBy { it.start }, 1.5), deadUnits.map { it.span }).sumOf { it.length }
        }
        // The build-up before a moment never includes dead time (menus, waiting, silence).
        return subtract(merge(chosen.sortedBy { it.start }, 1.5), deadUnits.map { it.span })
    }

    /** Keep everything, but if it's longer than the target, drop the weakest units first. */
    private fun fitToTarget(keep: List<Segment>, units: List<Unit>, target: Int?, intent: PromptIntent): List<Segment> {
        if (target == null) return keep
        var current = keep.toMutableList()
        var total = current.sumOf { it.length }
        if (total <= target) return current
        val ranked = units.filter { u -> keep.any { it == u.span } }.sortedBy { it.score }
        for (u in ranked) {
            if (total <= target) break
            if (intent.keepIntro && u.span.start < 5.0) continue
            if (current.remove(u.span)) total -= u.span.length
        }
        return current.sortedBy { it.start }
    }

    // ------------------------------------------------------------------ 4. tightening

    /**
     * Cuts filler words ("umm", "uh"), stutters ("I I I") and pauses between words longer than
     * [maxPause] out of [kept]. Returns the new segments, fillers cut and pauses cut.
     */
    fun tighten(kept: List<Segment>, words: List<Word>, removeFillers: Boolean, maxPause: Double): Triple<List<Segment>, Int, Int> {
        val cuts = mutableListOf<Segment>()
        var fillers = 0
        var pauses = 0
        words.forEachIndexed { i, w ->
            if (removeFillers) {
                val next = words.getOrNull(i + 1)
                val stutter = next != null && next.bare == w.bare && next.start - w.end < 0.4 && w.bare.length <= 4
                if (w.bare in FILLERS || stutter) {
                    cuts += Segment(w.start - 0.02, w.end + 0.02)
                    fillers++
                }
            }
            val next = words.getOrNull(i + 1) ?: return@forEachIndexed
            val gap = next.start - w.end
            if (gap > maxPause && gap < 8.0) {
                val keepEach = maxPause / 2
                cuts += Segment(w.end + keepEach, next.start - keepEach)
                pauses++
            }
        }
        if (cuts.isEmpty()) return Triple(kept, 0, 0)
        val sortedCuts = merge(cuts.filter { it.length > 0.05 }.sortedBy { it.start }, 0.0)
        val result = mutableListOf<Segment>()
        for (s in kept) {
            var start = s.start
            for (c in sortedCuts) {
                if (c.end <= start || c.start >= s.end) continue
                if (c.start > start) result += Segment(start, c.start)
                start = max(start, c.end)
            }
            if (s.end > start) result += Segment(start, s.end)
        }
        return Triple(result, fillers, pauses)
    }

    // ------------------------------------------------------------------ 5. effects

    private fun dressUp(kept: List<Segment>, analysis: Analysis, scores: Scores, style: EditStyle, zooms: Boolean): List<PlannedClip> {
        // The strongest peaks get a punch-in zoom of about 1.5 s.
        val zoomAt = if (zooms && style.peakZoom > 1.0) {
            scores.peaks.map { it * scores.step }
                .filter { t -> kept.any { t >= it.start && t < it.end } }
                .sortedByDescending { scores.total[(it / scores.step).toInt().coerceIn(0, scores.total.size - 1)] }
                .fold(mutableListOf<Double>()) { acc, t -> if (acc.none { abs(it - t) < 6.0 }) acc += t; acc }
                .take(8)
        } else {
            emptyList()
        }
        val zoomWindows = zoomAt.map { Segment(it - 0.4, it + 1.4) }
        val clips = mutableListOf<PlannedClip>()
        var previousEnd = -10.0
        var sentenceCount = 0
        for (s in kept) {
            val jump = s.start - previousEnd > 2.0 && clips.isNotEmpty()
            // Split around the zoom windows.
            val pieces = mutableListOf<Pair<Segment, Boolean>>()
            var start = s.start
            for (z in zoomWindows.filter { it.end > s.start && it.start < s.end }.sortedBy { it.start }) {
                val zs = max(start, z.start)
                val ze = min(s.end, z.end)
                if (zs - start >= 0.3) pieces += Segment(start, zs) to false
                if (ze - zs >= 0.3) pieces += Segment(zs, ze) to true else continue
                start = ze
            }
            if (s.end - start >= 0.05) pieces += Segment(start, s.end) to false
            pieces.forEachIndexed { k, (seg, zoomed) ->
                var zoom = if (zoomed) style.peakZoom else 1.0
                // Gentle punch-in on every Nth talking piece (classic jump-cut style).
                if (!zoomed && zooms && style.talkingZoomEvery > 0 && seg.length > 1.5 && analysis.words.any { it.start >= seg.start && it.end <= seg.end }) {
                    sentenceCount++
                    if (sentenceCount % style.talkingZoomEvery == 0) zoom = 1.08
                }
                clips += PlannedClip(seg, zoom = zoom, flash = k == 0 && jump && style.flashTransitions && zooms)
            }
            previousEnd = s.end
        }
        return clips
    }

    private fun moodFor(style: EditStyle, intent: PromptIntent) = intent.musicMood ?: when (intent.fastPace) {
        true -> MusicMood.Energetic
        false -> MusicMood.Calm
        null -> style.music
    }

    private fun bestMomentInOutput(clips: List<PlannedClip>, scores: Scores): Double {
        var bestScore = Double.NEGATIVE_INFINITY
        var bestAt = 0.0
        var offset = 0.0
        for (c in clips) {
            var t = c.source.start
            while (t < c.source.end) {
                val s = scores.total[(t / scores.step).toInt().coerceIn(0, scores.total.size - 1)]
                if (s > bestScore) { bestScore = s; bestAt = offset + (t - c.source.start) / c.speed }
                t += scores.step
            }
            offset += c.outputLength
        }
        return bestAt
    }

    companion object {
        /** [segments] with every part that falls inside [cuts] removed. */
        /** The parts of [segments] that are also inside [within]. */
        fun intersect(segments: List<Segment>, within: List<Segment>): List<Segment> =
            segments.flatMap { s ->
                within.mapNotNull { w ->
                    val a = max(s.start, w.start)
                    val b = min(s.end, w.end)
                    if (b - a > 0.01) Segment(a, b) else null
                }
            }.sortedBy { it.start }

        fun subtract(segments: List<Segment>, cuts: List<Segment>): List<Segment> {
            val result = mutableListOf<Segment>()
            val sortedCuts = cuts.sortedBy { it.start }
            for (s in segments) {
                var start = s.start
                for (c in sortedCuts) {
                    if (c.end <= start || c.start >= s.end) continue
                    if (c.start > start) result += Segment(start, c.start)
                    start = max(start, c.end)
                }
                if (s.end - start > 0.05) result += Segment(start, s.end)
            }
            return result.filter { it.length >= EditPlan.MIN_SEGMENT_SECONDS }
        }

        /**
         * Moves each kept piece's edges out to where the sound really starts and stops: when a quiet
         * stretch ends just before a piece (within [reach] seconds), the piece starts where the quiet
         * ends; when one starts just after, the piece ends there. So a word speech-to-text missed
         * ("Thanks" right after a long pause) isn't cut off. Pieces never grow into the quiet itself.
         */
        fun snapToSound(segments: List<Segment>, silences: List<Segment>, duration: Double, reach: Double = 1.5): List<Segment> {
            if (silences.isEmpty()) return segments
            return segments.map { seg ->
                val quietBefore = silences.filter { it.end <= seg.start + 0.05 && it.end >= seg.start - reach }.maxByOrNull { it.end }
                val quietAfter = silences.filter { it.start >= seg.end - 0.05 && it.start <= seg.end + reach }.minByOrNull { it.start }
                val start = quietBefore?.let { minOf(seg.start, (it.end - 0.08).coerceAtLeast(0.0)) } ?: seg.start
                val end = quietAfter?.let { maxOf(seg.end, (it.start + 0.08).coerceAtMost(duration)) } ?: seg.end
                Segment(start, end)
            }
        }

        /** Joins segments that touch or are within [gap] seconds of each other. */
        fun merge(segments: List<Segment>, gap: Double): List<Segment> {
            val result = mutableListOf<Segment>()
            for (s in segments.sortedBy { it.start }) {
                val last = result.lastOrNull()
                if (last != null && s.start - last.end <= gap) result[result.lastIndex] = Segment(last.start, max(last.end, s.end))
                else result += s
            }
            return result
        }

        /** A highlight reel keeps at most this share of the footage unless the prompt asks for more. */
        const val MAX_REEL_SHARE = 0.6

        /** Most plays in one montage. */
        const val MAX_MONTAGE_PLAYS = 40
        /** How long the slowed-down moment lasts in the footage (it plays twice as long). */
        const val SLOW_MO_SECONDS = 0.8
        /** The game sound's level under a montage's music. */
        const val MONTAGE_SOURCE_GAIN = 0.45

        /** Around each part a command removes, a little extra goes too (the bike entering and leaving). */
        const val REMOVE_MARGIN = 0.3
        /** "Only the parts with…": a little time kept around each part. */
        const val OBJECT_MARGIN = 0.3
        const val SPEECH_MARGIN = 1.0
        /** "Only the gunshots": half a second before the shot, a bit more after (the hit, the kill sound). */
        const val GUNSHOT_BEFORE = 0.5
        const val GUNSHOT_AFTER = 1.2
        /** Shots this close together are one burst of fire. */
        const val GUNSHOT_GAP = 0.6
        /** A removal must leave at least this much video. */
        const val MIN_LEFT_AFTER_REMOVE = 0.5
        /** After a command's cuts, scraps shorter than this go. */
        const val MIN_PIECE_AFTER_COMMAND = 0.3

        /** Cutting bad shots must leave at least this share of what was chosen (else they stay). */
        const val MIN_LEFT_AFTER_BAD_SHOTS = 0.3

        /** A piece shorter than this, right next to a cut bad shot, is a scrap: it goes too. */
        const val MIN_PIECE_NEXT_TO_BAD_SHOT = 1.0

        /** In gameplay a moment counts as a highlight when it's this far from typical towards the best. */
        const val STRONG_MOMENT_SHARE = 0.4

        /** A gameplay reel is at least this long (or the target, if shorter), even in a quiet match. */
        const val MIN_REEL_SECONDS = 20.0

        /** A word with nothing else said within this many seconds of it is probably game sound. */
        const val LONE_WORD_GAP = 1.5

        /** Fewer trusted words than this in gameplay: nobody's talking, so no captions. */
        const val MIN_COMMENTARY_WORDS = 6

        val FILLERS = setOf("um", "umm", "ummm", "uh", "uhh", "uhm", "erm", "er", "ah", "ahh", "hmm", "hm", "mm", "mhm", "eh")

        /** Words that usually mean something exciting just happened (English and Hindi/Hinglish). */
        val HYPE_WORDS = setOf(
            "wow", "yes", "yess", "yesss", "omg", "insane", "crazy", "headshot", "ace", "clutch", "victory", "boom",
            "gg", "nice", "noo", "nooo", "noooo", "what", "unbelievable", "epic", "legendary", "killed", "kill",
            "bhai", "bhaiya", "maza", "mast", "jeet", "jeeta", "kamaal", "zabardast", "op", "lit", "fire",
            "भाई", "मज़ा", "मजा", "जीत", "कमाल", "जबरदस्त", "क्या",
        )
        val HYPE_PHRASES = setOf(
            "lets go", "let s", "oh my", "no way", "oh no", "three stars", "3 stars", "double kill", "triple kill",
            "one tap", "kya baat", "maza aa", "oh god", "what the",
        )
    }
}
