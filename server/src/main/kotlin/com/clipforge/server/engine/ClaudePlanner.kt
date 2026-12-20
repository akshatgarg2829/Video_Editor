package com.clipforge.server.engine

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.models.beta.AnthropicBeta
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.MessageCreateParams
import com.clipforge.server.video.Segment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Duration
import java.util.Locale

/**
 * The optional "smart" planner: a large language model (Claude) reads the transcript, the
 * measured scores and the user's prompt, and chooses which moments make the edit, then writes
 * the title, description and tags. It understands prompts the built-in reader can't ("keep the
 * part where I explain the bug, skip the lobby, end on the win").
 *
 * It's used only when an Anthropic API key is set (`ANTHROPIC_API_KEY`). Then the transcript and
 * the prompt (text only, never the video) are sent to Anthropic. Anything that goes wrong (no
 * network, a refusal, an answer that doesn't fit) falls back to the built-in planner.
 */
class ClaudePlanner(
    private val model: String = DEFAULT_MODEL,
    private val client: AnthropicClient = AnthropicOkHttpClient.builder().fromEnv().timeout(Duration.ofSeconds(120)).maxRetries(2).build(),
) {
    @Serializable
    private data class Answer(
        val keep: List<Int> = emptyList(),
        val title: String = "",
        val description: String = "",
        val tags: List<String> = emptyList(),
        val note: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Serializable
    private data class CommandAnswer(
        val action: String = "none",
        val objects: List<String> = emptyList(),
        val gunshots: Boolean = false,
        val words: List<String> = emptyList(),
        val said: String = "",
        val mute: Boolean = false,
        val denoise: Boolean = false,
        val unknown: List<String> = emptyList(),
        val before: Double? = null,
        val after: Double? = null,
        val shorts: Int? = null,
        @kotlinx.serialization.SerialName("short_seconds") val shortSeconds: Int? = null,
        val montage: Boolean = false,
        @kotlinx.serialization.SerialName("best_first") val bestFirst: Boolean = false,
    )

    /**
     * Reads the description into an [EditCommand], whatever the phrasing or language. Only the
     * description and the list of object names are sent (not the video). Null when it fails;
     * the built-in reader is used then.
     */
    suspend fun readCommand(brief: String): EditCommand? {
        if (brief.isBlank()) return null
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(2000L)
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .system(COMMAND_SYSTEM)
            .addUserMessage("Object names: ${com.clipforge.server.engine.vision.YoloxDetector.LABELS.joinToString(", ")}\n\nDescription: ${brief.take(2000)}")
            .build()
        val message = withContext(Dispatchers.IO) { client.beta().messages().create(params) }
        if (message.stopReason().orElse(null) == BetaStopReason.REFUSAL) return null
        val text = message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n")
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val a = json.decodeFromString<CommandAnswer>(text.substring(start, end + 1))
        val known = com.clipforge.server.engine.vision.YoloxDetector.LABELS.toSet()
        val targets = buildList {
            val objects = a.objects.map { it.lowercase().trim() }.filter { it in known }.toSet()
            if (objects.isNotEmpty()) add(CommandTarget(TargetKind.Object, objects, a.said.ifBlank { objects.joinToString("/") }))
            if (a.gunshots) add(CommandTarget(TargetKind.Gunshot, setOf("gunshot"), "gunshots"))
            val words = a.words.map { w -> w.lowercase().filter { it.isLetterOrDigit() } }.filter { it.isNotEmpty() }.toSet()
            if (words.isNotEmpty()) add(CommandTarget(TargetKind.Speech, words, words.joinToString(" ")))
        }
        val action = when (a.action.lowercase()) {
            "remove" -> CommandAction.Remove
            "keep_only", "keeponly", "keep only" -> CommandAction.KeepOnly
            else -> CommandAction.None
        }
        return EditCommand(
            action = if (targets.isEmpty()) CommandAction.None else action,
            targets = if (action == CommandAction.None) emptyList() else targets,
            muteSource = a.mute,
            denoise = a.denoise,
            unknownThings = a.unknown.map { it.take(40) }.take(5),
            before = a.before?.coerceIn(0.0, 10.0),
            after = a.after?.coerceIn(0.0, 10.0),
            shortsCount = a.shorts?.takeIf { it >= 2 }?.coerceAtMost(CommandReader.MAX_SHORTS),
            shortSeconds = a.shortSeconds?.coerceIn(3, 180),
            montage = a.montage,
            montageBestFirst = a.bestFirst,
            readBy = "claude",
        )
    }

    suspend fun refine(analysis: Analysis, request: EditRequest, intent: PromptIntent, local: EditDecision, planner: EditPlanner): EditDecision {
        val context = planner.context(analysis, request, intent)
        // Long footage has thousands of units: join neighbours so the list stays readable.
        val units = compact(context.units, 400)
        val prompt = buildPrompt(units, analysis, request, context.target) +
            "\nFootage kind: ${context.kind.kind.label}. How to edit this kind:\n${context.skill.instructions}\n" +
            (if (!context.command.isEmpty) "\nThe request was read as: ${context.command.describe().joinToString(", ")}. Those cuts are applied after your choice.\n" else "")
        val params = MessageCreateParams.builder()
            .model(model)
            .maxTokens(8000L)
            .outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.MEDIUM).build())
            // If this model declines, the server retries on another suitable model.
            .fallbacksDefault()
            .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
            .system(SYSTEM)
            .addUserMessage(prompt)
            .build()
        val message = withContext(Dispatchers.IO) { client.beta().messages().create(params) }
        if (message.stopReason().orElse(null) == BetaStopReason.REFUSAL) error("the model declined this request")
        val text = message.content().mapNotNull { it.text().orElse(null)?.text() }.joinToString("\n")
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) error("no JSON in the answer")
        val answer = json.decodeFromString<Answer>(text.substring(start, end + 1))

        val chosen = answer.keep.distinct().mapNotNull { units.getOrNull(it)?.span }.sortedBy { it.start }
        if (chosen.isEmpty() || chosen.sumOf { it.length } < 3.0) error("the answer kept nothing")
        val decision = planner.finish(analysis, request, intent, chosen, context)
        val summary = decision.summary.copy(
            title = answer.title.ifBlank { decision.summary.title }.take(100),
            description = answer.description.ifBlank { decision.summary.description }.take(1500),
            tags = answer.tags.ifEmpty { decision.summary.tags }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.take(15),
            actions = listOfNotNull(answer.note.takeIf { it.isNotBlank() }?.let { "AI planner: ${it.take(300)}" }) + decision.summary.actions,
            planner = "claude",
        )
        return decision.copy(summary = summary)
    }

    private fun buildPrompt(units: List<EditPlanner.Unit>, analysis: Analysis, request: EditRequest, target: Int?): String {
        val sb = StringBuilder()
        sb.appendLine("Edit type: ${request.type.dbValue}. Output shape: ${request.aspectRatio.dbValue}.")
        sb.appendLine("Footage length: ${Summarizer.clock(analysis.info.duration)}. Spoken language: ${analysis.language}.")
        sb.appendLine("Target length: ${target?.let { "about $it seconds" } ?: "no limit: keep everything worth keeping"}.")
        sb.appendLine("Creator's request: ${request.brief.ifBlank { "(none)" }}")
        sb.appendLine()
        sb.appendLine("Units (id | start-end seconds | score: higher = more exciting | dead = silent/still | what's said):")
        units.forEachIndexed { i, u ->
            sb.append(i).append(" | ").append(f(u.span.start)).append('-').append(f(u.span.end)).append(" | ")
            sb.append(f(u.score)).append(if (u.dead) " | dead" else "").append(" | ").appendLine(u.text.take(220).ifBlank { "(no speech)" })
        }
        return sb.toString()
    }

    private fun f(v: Double) = String.format(Locale.ROOT, "%.1f", v)

    /** Joins neighbouring non-speech units until there are at most [max]. */
    private fun compact(units: List<EditPlanner.Unit>, max: Int): List<EditPlanner.Unit> {
        var list = units
        while (list.size > max) {
            val merged = mutableListOf<EditPlanner.Unit>()
            var i = 0
            while (i < list.size) {
                val a = list[i]
                val b = list.getOrNull(i + 1)
                if (b != null && (!a.speech || !b.speech)) {
                    merged += EditPlanner.Unit(
                        Segment(a.span.start, b.span.end), a.speech || b.speech, a.dead && b.dead,
                        (a.score * a.span.length + b.score * b.span.length) / (a.span.length + b.span.length).coerceAtLeast(0.01),
                        listOf(a.text, b.text).filter { it.isNotBlank() }.joinToString(" "),
                    )
                    i += 2
                } else {
                    merged += a
                    i++
                }
            }
            if (merged.size == list.size) break
            list = merged
        }
        return list
    }

    companion object {
        const val DEFAULT_MODEL = "claude-opus-5-5"

        private val COMMAND_SYSTEM = """
            You read a creator's request for a video edit and turn it into a JSON command. The request may be English,
            Hindi or Hinglish, with spelling mistakes.
            - action: "remove" (cut out the parts with something), "keep_only" (keep only those parts, cut everything else),
              or "none" (the request isn't about specific things in the video, e.g. "make it energetic").
            - objects: names from the given object list for things visible in the picture (a "bike" in India usually means
              "motorcycle"; include "bicycle" too if unclear). Only names from the list.
            - gunshots: true if it's about shots, gunfire, firing, explosions (game or real).
            - words: spoken words the creator wants kept or removed ("the part where I say subscribe" → ["subscribe"]).
            - said: how the creator named the thing, in a few words ("bike").
            - mute: true if the video's own sound should be removed ("mute", "remove the background audio", "no sound").
            - denoise: true if background noise should be cleaned but the sound kept.
            - unknown: things asked about that aren't in the object list and aren't sounds or words (e.g. "trees").
            - before / after: seconds of margin if the request says so, else null.
            - shorts: how many separate videos to make if the request asks for several ("10 shorts", "5 reels"), else null.
            - short_seconds: the length of each of those in seconds ("of 10 s each"), else null.
            - montage: true if the creator wants a montage / frag movie (short plays cut to music).
            - best_first: true if the montage should open with the best play (else it ends on it).
            Answer with only the JSON object:
            {"action": "...", "objects": [], "gunshots": false, "words": [], "said": "", "mute": false, "denoise": false, "unknown": [], "before": null, "after": null, "shorts": null, "short_seconds": null, "montage": false, "best_first": false}
        """.trimIndent()

        private val SYSTEM = """
            You are the editor inside a video editing app for creators (YouTube videos, Shorts, gaming highlights, podcasts).
            You get the footage as numbered units: spoken sentences and the stretches between them, each with a score
            measured from loudness, motion, sudden volume peaks and excited words.
            Choose the units that make the best edit for the edit type and the creator's request:
            - Follow the request first. Keep the story understandable: don't cut a sentence's setup from its payoff.
            - Shorts and gaming highlights: the strongest moments only, near the target length, with a strong first 3 seconds.
            - YouTube and podcasts: keep everything worth keeping, drop dead units, rambling and repeats; respect the target length.
            - Never keep units marked dead unless the request asks for them.
            Then write a title (under 70 characters, no clickbait lies), a short description, and up to 12 tags.
            Answer with only a JSON object:
            {"keep": [unit ids in time order], "title": "...", "description": "...", "tags": ["..."], "note": "one sentence on what you chose and why"}
        """.trimIndent()
    }
}
