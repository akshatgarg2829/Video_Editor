package com.clipforge.server.engine

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/** What a montage is made of. */
@Serializable
enum class MontageStyle(val id: String, val label: String) {
    /** Gunfights that end in a kill: the shots, then the enemy going down. */
    @SerialName("kills") Kills("kills", "kill shots"),
    /** Laughs, shouts and reactions ("bro what", "no way"). */
    @SerialName("funny") Funny("funny", "funny moments"),
    /** The loudest, busiest moments of any kind. */
    @SerialName("hype") Hype("hype", "hype moments"),
    /** Mostly kills, with a funny moment every few plays. */
    @SerialName("mix") Mix("mix", "kills and funny moments");

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** The order of the plays. */
@Serializable
enum class MontageOrder(val id: String) {
    /** Weaker plays first, the best one last: the classic montage build-up. */
    @SerialName("buildup") BuildUp("buildup"),
    /** The best play first, as a hook. */
    @SerialName("best_first") BestFirst("best_first"),
    /** In the order they happened. */
    @SerialName("story") Story("story");

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id }
    }
}

/** One moment worth a play: [at] is the key instant (the kill, the punchline), [strength] ranks it. */
data class Moment(val at: Double, val from: Double, val to: Double, val strength: Double, val kind: MomentKind)

enum class MomentKind { Kill, Funny, Hype }

/**
 * Finds the moments a montage is made of, from what the analysis measured.
 *
 * **Kills.** A gunfight is a run of sudden sounds (shots) with short gaps. It ends when someone
 * goes down, so the kill is taken to be the **last shot** of the run. Shots at the very start of a
 * spoken word are left out (that's the voice, not a gun). A run counts as a kill when it has two
 * shots or more, or one shot followed by the kill feed changing. Its strength grows with:
 * - the number of shots;
 * - how loud it is against the rest of the video;
 * - the **kill feed**: the top-right corner of the picture changing on its own just after the
 *   last shot, which is where shooters show "You ▸ Enemy";
 * - excited words right after it ("let's go", "headshot", "ace").
 *
 * **Funny.** Laughter that Whisper heard, laugh and reaction words ("haha", "lol", "bro", "what",
 * "no way", "bhai"), and shouts (talking much louder than usual). The play covers the sentence it's
 * in, so the joke has its setup.
 *
 * **Hype.** The highest points of the general score: loud, busy, excited.
 */
object MomentFinder {
    /** Shots further apart than this belong to different fights. */
    const val FIGHT_GAP = 2.5

    fun kills(analysis: Analysis): List<Moment> {
        val step = analysis.bursts.step.takeIf { it > 0 } ?: return emptyList()
        val wordStarts = analysis.words.map { it.start }
        val shots = analysis.bursts.values.withIndex()
            .filter { (_, v) -> v > 0 }
            .map { (i, v) -> i * step to v }
            .filter { (t, _) -> wordStarts.none { kotlin.math.abs(it - t) < 0.15 } }
        if (shots.isEmpty()) return emptyList()
        val fights = mutableListOf<MutableList<Pair<Double, Double>>>()
        for (s in shots) {
            val last = fights.lastOrNull()
            if (last != null && s.first - last.last().first <= FIGHT_GAP) last += s else fights += mutableListOf(s)
        }
        val loudMedian = analysis.loudness.values.filter { it > -50 }.sorted().let { if (it.isEmpty()) -30.0 else it[it.size / 2] }
        val loud = analysis.loudness
        fun isLoud(t: Double) = (loud.values.getOrNull((t / loud.step).toInt()) ?: -90.0) >= loudMedian + FIGHT_DB
        return fights.mapNotNull { fight ->
            val first = fight.first().first
            // Shooting usually goes on after the shots heard as "sudden" (each one is less sudden than
            // the first): the fight lasts while it stays loud, and ends with the kill.
            var kill = fight.last().first
            while (kill + loud.step <= fight.last().first + 3.0 && isLoud(kill + loud.step)) kill += loud.step
            val count = fight.sumOf { it.second }
            val feed = cornerAfter(analysis, kill)
            if (count < 2 && feed < KILL_FEED && kill - first < 1.0) return@mapNotNull null
            val peak = (first - 0.3..kill + 0.3).let { r -> loud.values.withIndex().filter { (i, _) -> i * loud.step in r }.maxOfOrNull { it.value } } ?: loudMedian
            val cheer = analysis.words.count { it.start in kill..(kill + 3.0) && it.bare in EditPlanner.HYPE_WORDS }
            val strength = min(count, 12.0) / 3 + ((peak - loudMedian) / 6).coerceIn(0.0, 2.0) + min(kill - first, 4.0) / 4 +
                (if (feed >= KILL_FEED) 2.0 else 0.0) + cheer * 0.7
            Moment(kill, first, kill + 0.8, strength, MomentKind.Kill)
        }
    }

    fun funny(analysis: Analysis): List<Moment> {
        val words = analysis.words
        val sentences = EditPlanner().sentences(words)
        val loud = analysis.loudness
        val speechLoud = words.mapNotNull { w -> loud.values.getOrNull((w.start / loud.step).toInt()) }.sorted()
        val typical = if (speechLoud.isEmpty()) -30.0 else speechLoud[speechLoud.size / 2]
        val cues = mutableListOf<Pair<Double, Double>>() // time, weight
        analysis.laughs.forEach { cues += it to 2.5 }
        words.forEachIndexed { i, w ->
            val pair = if (i + 1 < words.size) w.bare + " " + words[i + 1].bare else ""
            var weight = 0.0
            if (w.bare in FUNNY_WORDS || pair in FUNNY_PHRASES) weight += 1.5
            val level = loud.values.getOrNull((w.start / loud.step).toInt())
            if (level != null && level - typical >= SHOUT_DB) weight += 1.0
            if (w.text.contains('!') || w.text.contains('?')) weight += 0.3
            if (weight > 0) cues += w.start to weight
        }
        if (cues.isEmpty()) return emptyList()
        // One moment per sentence (or per laugh outside speech), with its cues added up.
        val moments = mutableListOf<Moment>()
        for (s in sentences) {
            val a = s.first().start
            val b = s.last().end
            val inside = cues.filter { it.first in (a - 0.3)..(b + 1.5) }
            if (inside.isEmpty()) continue
            val peak = inside.maxBy { it.second }.first
            moments += Moment(peak, a, b + 1.0, inside.sumOf { it.second }, MomentKind.Funny)
        }
        for ((t, w) in cues) {
            if (moments.none { t in (it.from - 0.3)..(it.to + 0.5) }) moments += Moment(t, t - 2.0, t + 1.5, w, MomentKind.Funny)
        }
        return moments
    }

    fun hype(scores: EditPlanner.Scores, duration: Double): List<Moment> {
        val step = scores.step
        val reach = max(1, (1.5 / step).toInt())
        return scores.total.indices.filter { i ->
            i * step < duration && (max(0, i - reach)..min(scores.total.size - 1, i + reach)).all { scores.total[it] <= scores.total[i] }
        }.map { i -> Moment(i * step, i * step - 1.0, i * step + 1.0, scores.total[i], MomentKind.Hype) }
    }

    /** The strongest corner change in the 2 s after [t] (the kill feed updating). */
    private fun cornerAfter(analysis: Analysis, t: Double): Double =
        analysis.scenes.chunks.filter { it.start in (t - 0.25)..(t + 2.0) }.maxOfOrNull { it.corner } ?: 0.0

    /** A fight is this many dB louder than the video's usual level. */
    const val FIGHT_DB = 5.0

    /** A corner change at least this big is read as a new kill-feed entry. */
    const val KILL_FEED = 0.04

    /** Talking this many dB louder than usual is a shout. */
    const val SHOUT_DB = 8.0

    val FUNNY_WORDS = setOf(
        "haha", "hahaha", "lol", "lmao", "lmfao", "rofl", "bruh", "bro", "dude", "what", "why", "how", "wtf", "omg",
        "nooo", "noooo", "wait", "huh", "hehe", "yaar", "arey", "arre", "abe", "bhai", "kya", "pagal", "hasi", "mazak",
        "हाहा", "क्या", "भाई", "अरे",
    )
    val FUNNY_PHRASES = setOf(
        "no way", "oh no", "what the", "are you", "bro what", "how did", "why did", "i cant", "oh my", "kya kar", "kya hua",
        "ye kya", "arey yaar", "bhai kya",
    )
}
