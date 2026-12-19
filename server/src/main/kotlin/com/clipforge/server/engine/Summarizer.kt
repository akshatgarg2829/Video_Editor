package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlin.math.roundToInt

/**
 * Explains an edit in plain words: what was done (with numbers), the best moments, a title,
 * description and tags for publishing, and suggestions for another version.
 */
object Summarizer {

    fun summarize(
        analysis: Analysis,
        request: EditRequest,
        intent: PromptIntent,
        plan: RenderPlan,
        scores: EditPlanner.Scores,
        units: List<EditPlanner.Unit>,
        fillersCut: Int,
        pausesCut: Int,
        highlightMode: Boolean,
        badShots: EditPlanner.BadShotCut = EditPlanner.BadShotCut(emptyList()),
        context: EditPlanner.Context? = null,
    ): EditSummary {
        val source = analysis.info.duration
        val output = plan.outputSeconds
        val actions = mutableListOf<String>()
        // What the footage is, and what the description was understood as.
        var understood: String? = null
        if (context != null) {
            val kind = context.kind
            if (kind.confidence > 0) actions += "Video type: ${kind.kind.label} (${kind.reasons.joinToString(", ")})."
            val command = context.command
            if (!command.isEmpty) {
                understood = command.describe().joinToString(", ").replaceFirstChar { it.uppercase() }
                actions += "Understood${if (command.readBy == "claude") " (AI)" else ""}: $understood."
            }
            val cuts = context.cuts
            if (cuts.parts > 0) {
                val what = command.targets.joinToString(" or ") { t -> if (t.kind == TargetKind.Gunshot) "gunshots" else t.said.ifBlank { t.labels.joinToString("/") } }
                val n = cuts.parts
                actions += if (cuts.allowed != null) "Kept only the $n ${if (n == 1) "part" else "parts"} with $what (${clock(cuts.seconds)}), from anywhere in the video."
                else "Removed $n ${if (n == 1) "part" else "parts"} with $what (${clock(cuts.seconds)}), from anywhere in the video."
            }
            actions += cuts.notes
            command.unknownThings.forEach { actions += "Can't recognise \"$it\" in videos yet, so that part of the request was skipped." }
            if (command.muteSource && plan.muteSource) actions += "Muted the video's own sound."
            if (request.brief.isNotBlank() && command.isEmpty && intent.describe().isEmpty() && command.unknownThings.isEmpty()) {
                understood = "Didn't understand the description"
                actions += "Didn't understand the description, so this is a normal edit. Try: \"remove the parts with a bike\", " +
                    "\"only the gunshots\", \"mute the sound\" or \"30 seconds of the best moments\"."
            }
        }
        if (intent.describe().isNotEmpty()) actions += "Followed your prompt: " + intent.describe().joinToString(", ") + "."
        if (highlightMode) {
            actions += "Picked the ${plan.clips.map { it.source }.let { EditPlanner.merge(it, 1.5).size }} best moments from ${clock(source)} of footage."
        }
        val removed = source - output
        if (removed >= 1) actions += "Cut ${clock(removed)} (${(removed / source * 100).roundToInt()}%): ${clock(source)} → ${clock(output)}."
        val deadUnits = units.count { it.dead }
        if (!highlightMode && deadUnits > 0 && request.removeSilences) actions += "Removed $deadUnits silent or dead stretches."
        if (fillersCut > 0) actions += "Removed $fillersCut filler words and stutters."
        if (pausesCut > 0) actions += "Tightened $pausesCut long pauses."
        val zooms = plan.clips.count { it.zoom > 1.0 }
        if (zooms > 0) actions += "Added $zooms punch-in zooms on the strongest moments."
        val flashes = plan.clips.count { it.flash }
        if (flashes > 0) actions += "Added $flashes flash transitions between jumps."
        if (plan.reframe == Reframe.FitBlur) actions += "Kept the whole gameplay in frame with a blurred background."
        else if (request.aspectRatio != AspectRatio.Landscape) actions += "Reframed to ${if (request.aspectRatio == AspectRatio.Portrait) "9:16" else "1:1"}."
        plan.color?.let { actions += "Colour graded (${it.label})." }
        if (plan.denoise) actions += "Cleaned background noise from the voice."
        if (plan.levelLoudness) actions += "Levelled the volume to YouTube's loudness (-14 LUFS)."
        plan.music?.let { actions += "Added ${it.label} background music that ducks under speech." }
        for ((problem, seconds) in badShots.removed) {
            actions += "Cut ${clock(seconds)} of shots that were ${problem.words}."
        }
        if (badShots.keptAnyway >= 1) actions += "Kept ${clock(badShots.keptAnyway)} of dark, blurry or sideways shots: cutting them would leave too little."
        val seen = analysis.scenes.labelSeconds().filter { it.second >= 1.0 }.take(6)
        if (seen.isNotEmpty()) actions += "Saw in the video: " + seen.joinToString { "${it.first} (${clock(it.second)})" } + "."
        if (plan.captions.isNotEmpty()) actions += "Burned in ${plan.captions.size} ${if (plan.captionStyle == CaptionStyle.Bold) "word-by-word" else ""} captions.".replace("  ", " ")

        val highlights = topMoments(plan, scores, analysis)
        val keywords = keywords(analysis.words, 6)
        val game = intent.game
        val title = title(request.type, game, keywords, units, highlightMode)
        val tags = (listOfNotNull(game) + keywords + typeTags(request.type)).map { it.lowercase() }.distinct().take(12)
        val description = description(request.type, game, output, highlights, units, plan)

        return EditSummary(
            title = title,
            description = description,
            tags = tags,
            actions = actions,
            videoKind = context?.kind?.takeIf { it.confidence > 0 }?.kind?.id,
            understood = understood,
            seen = analysis.scenes.labelSeconds().filter { it.second >= 1.0 }.take(10).map { SeenLabel(it.first, (it.second * 10).roundToInt() / 10.0) },
            highlights = highlights,
            suggestions = suggestions(analysis, request, plan, output, highlightMode),
            sourceSeconds = source,
            outputSeconds = output,
        )
    }

    private fun topMoments(plan: RenderPlan, scores: EditPlanner.Scores, analysis: Analysis): List<Highlight> {
        val found = mutableListOf<Pair<Double, Double>>() // output time, score
        var offset = 0.0
        for (c in plan.clips) {
            for (p in scores.peaks) {
                val t = p * scores.step
                if (t >= c.source.start && t < c.source.end) found += (offset + t - c.source.start) to scores.total[p]
            }
            offset += c.source.length
        }
        return found.sortedByDescending { it.second }
            .fold(mutableListOf<Pair<Double, Double>>()) { acc, x -> if (acc.none { kotlin.math.abs(it.first - x.first) < 5 }) acc += x; acc }
            .take(5).sortedBy { it.first }
            .map { (t, _) -> Highlight(t, label(t, plan, analysis)) }
    }

    private fun label(outputTime: Double, plan: RenderPlan, analysis: Analysis): String {
        val words = CaptionBuilder.onOutput(analysis.words, plan.clips).filter { kotlin.math.abs(it.start - outputTime) < 2.5 }
        val hype = words.firstOrNull { it.bare in EditPlanner.HYPE_WORDS }
        return when {
            hype != null -> "\"${hype.text.trim().trimEnd('.', ',')}\" moment"
            words.isNotEmpty() -> "\"" + words.take(5).joinToString(" ") { it.text.trim() } + "…\""
            else -> "Loudest action"
        }
    }

    private val STOP = setOf(
        "the", "and", "you", "that", "this", "with", "have", "for", "are", "was", "but", "not", "they", "what", "your",
        "just", "like", "from", "there", "here", "then", "them", "will", "about", "into", "when", "where", "which", "were",
        "been", "would", "could", "should", "their", "really", "very", "going", "gonna", "okay", "yeah", "because", "today",
        "some", "also", "only", "know", "think", "right", "want", "get", "got", "let", "lets", "can", "all", "one", "out",
        "thing", "things", "everyone", "everybody", "channel", "video", "videos", "welcome", "back", "first", "second",
        "third", "next", "time", "guys", "hello", "subscribe", "something", "anything", "nothing", "stuff", "make", "made",
        "keep", "show", "important", "really", "people", "happens", "happen", "watching", "watch", "quiet", "parts", "part",
        "good", "great", "much", "many", "need", "look", "going", "come", "said", "says", "start", "thanks", "thank",
        "हम", "है", "हैं", "के", "की", "का", "में", "और", "यह", "से", "को", "तो", "भी", "पर",
    )

    fun keywords(words: List<Word>, count: Int): List<String> =
        words.map { it.bare }.filter { it.length >= 4 && it !in STOP && !it.all(Char::isDigit) }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
            .filter { it.value >= 2 || words.size < 40 }.take(count).map { it.key }

    /**
     * The video's own topic sentence, if it says one: "today I want to show you how I edit my
     * videos" → "How I Edit My Videos". Creators usually announce the topic in the first minute.
     */
    fun announcedTopic(units: List<EditPlanner.Unit>): String? {
        val pattern = Regex(
            "(?:i\\s+(?:want|wanna|am going|'m going|will|'ll)\\s+(?:to\\s+)?(?:show you|talk about|teach you|tell you about|explain)|" +
                "let'?s talk about|we(?:'re| are)(?: going to)? (?:talk about|look at|learn)|this video is about|in this video,?\\s+(?:i|we)(?:'ll| will)?\\s+(?:show you|talk about))\\s+(.{6,70}?)(?:[.!?]|$)",
            RegexOption.IGNORE_CASE,
        )
        val small = setOf("a", "an", "the", "and", "or", "of", "to", "in", "on", "at", "for", "with")
        for (u in units.filter { it.speech }.take(12)) {
            val topic = pattern.find(u.text)?.groupValues?.get(1)?.trim()?.trimEnd(',', ' ') ?: continue
            if (topic.split(" ").size < 2) continue
            return topic.split(" ").mapIndexed { i, w ->
                if (i > 0 && w.lowercase() in small) w.lowercase() else w.replaceFirstChar(Char::uppercase)
            }.joinToString(" ")
        }
        return null
    }

    private fun title(type: ProjectType, game: String?, keywords: List<String>, units: List<EditPlanner.Unit>, highlights: Boolean): String {
        val topic = keywords.take(2).joinToString(" & ") { it.replaceFirstChar(Char::uppercase) }
        val announced = announcedTopic(units)
        // A Short's title is its hook: the first good sentence; otherwise the strongest one.
        val lines = units.filter { it.speech && it.text.length in 12..70 }
        val bestLine = (lines.firstOrNull { it.score > 0 } ?: lines.maxByOrNull { it.score })?.text?.trim()
        return when {
            game != null && highlights -> "$game Highlights: The Best Moments"
            announced != null && type != ProjectType.Shorts -> announced
            game != null -> "$game Gameplay" + if (topic.isNotEmpty()) " – $topic" else ""
            type == ProjectType.Shorts && bestLine != null -> bestLine.trimEnd('.', ',').replaceFirstChar(Char::uppercase)
            type == ProjectType.Gaming -> "Gaming Highlights" + if (topic.isNotEmpty()) ": $topic" else ""
            type == ProjectType.Podcast && topic.isNotEmpty() -> "Podcast: $topic"
            topic.isNotEmpty() -> topic
            else -> "My ${type.dbValue.replaceFirstChar(Char::uppercase)} Video"
        }.take(90)
    }

    private fun description(type: ProjectType, game: String?, output: Double, highlights: List<Highlight>, units: List<EditPlanner.Unit>, plan: RenderPlan): String {
        val sb = StringBuilder()
        val intro = units.firstOrNull { it.speech && it.text.length > 20 }?.text
        when {
            game != null -> sb.append("The best moments from my $game session.")
            intro != null -> sb.append(intro.take(200))
            else -> sb.append("Edited with Clipforge AI.")
        }
        if (type != ProjectType.Shorts && highlights.size >= 2 && output > 60) {
            sb.append("\n\n")
            sb.append("0:00 Start\n")
            highlights.filter { it.atSeconds > 5 }.forEach { sb.append(clock(it.atSeconds)).append(' ').append(it.label.trim('"')).append('\n') }
        }
        return sb.toString().trim().take(1500)
    }

    private fun typeTags(type: ProjectType) = when (type) {
        ProjectType.YouTube -> listOf("youtube")
        ProjectType.Shorts -> listOf("shorts", "short")
        ProjectType.Gaming -> listOf("gaming", "gameplay", "highlights")
        ProjectType.Podcast -> listOf("podcast")
    }

    private fun suggestions(analysis: Analysis, request: EditRequest, plan: RenderPlan, output: Double, highlightMode: Boolean): List<Suggestion> {
        val list = mutableListOf<Suggestion>()
        if (plan.music == null) list += Suggestion("music", "Add background music", "Royalty-free music that gets quieter whenever someone talks.", mapOf("music" to "true"))
        if (plan.captions.isEmpty() && analysis.words.size >= 5) list += Suggestion("captions", "Add captions", "${analysis.words.size} spoken words found. Captions keep viewers watching with the sound off.", mapOf("captions" to "true"))
        if (plan.captions.isNotEmpty() && plan.captionStyle == CaptionStyle.Classic) list += Suggestion("bold_captions", "Bold word-by-word captions", "Big captions that highlight each word as it's said, the Shorts style.", mapOf("captionStyle" to "bold"))
        if (request.type != ProjectType.Shorts && output > 20) {
            val seconds = minOf(45, (output * 0.6).toInt().coerceAtLeast(15))
            // "an 18-second", "an 8-second", "an 11-second": the number is read aloud.
            val article = if (seconds == 11 || seconds == 18 || seconds.toString().startsWith("8")) "an" else "a"
            list += Suggestion("short", "Make $article $seconds-second Short", "The best moments, vertical, with bold captions.", mapOf("type" to "shorts", "aspectRatio" to "portrait", "target" to "$seconds"))
        }
        if (plan.clips.none { it.zoom > 1.0 }) list += Suggestion("zooms", "Punch-in zooms", "Zoom in on the strongest moments to make them hit harder.", mapOf("hypeFx" to "true"))
        if (plan.color == null) list += Suggestion("color", "Colour grade", "Richer colours and contrast.", mapOf("colorGrade" to "true"))
        if (!highlightMode && output > 120) list += Suggestion("tighten", "Tighten to 2 minutes", "Keep only the strongest parts.", mapOf("target" to "120"))
        if (request.type == ProjectType.Gaming && request.aspectRatio == AspectRatio.Landscape) list += Suggestion("vertical", "Vertical version", "The whole gameplay in a 9:16 frame over a blurred background.", mapOf("aspectRatio" to "portrait", "target" to "60"))
        if (!request.cleanAudio && analysis.info.hasAudio) list += Suggestion("audio", "Clean up the sound", "Reduce background noise and even out the volume.", mapOf("cleanAudio" to "true"))
        return list.take(5)
    }

    fun clock(seconds: Double): String {
        val s = seconds.roundToInt().coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
    }
}
