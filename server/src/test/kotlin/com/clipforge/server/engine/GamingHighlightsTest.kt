package com.clipforge.server.engine

import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A 4-minute match: game sound all the time (never silent, picture always moving), and two
 * fights, at 60–66 s and 170–176 s, where gunshots and a kill sound burst out. Nobody talks.
 */
class GamingHighlightsTest {
    private val step = 0.5
    private val duration = 240.0
    private val fights = listOf(60.0..66.0, 170.0..176.0)

    private fun inFight(t: Double) = fights.any { t in it }

    private fun gameplay(words: List<Word> = emptyList()): Analysis {
        val n = (duration / step).toInt() + 1
        return Analysis(
            info = VideoInfo(duration, 1920, 1080, hasAudio = true),
            // Gunfire is only a little louder on average: most of a match sounds the same.
            loudness = Timeline(step, List(n) { i -> if (inFight(i * step)) -16.0 else -19.0 + (i % 3) }),
            motion = Timeline(step, List(n) { i -> if (inFight(i * step)) 0.12 else 0.08 + (i % 4) * 0.01 }),
            silences = emptyList(),
            sceneCuts = emptyList(),
            words = words,
            language = "en",
            bursts = Timeline(step, List(n) { i -> if (inFight(i * step)) 2.0 else if (i % 40 == 0) 1.0 else 0.0 }),
        )
    }

    private val planner = EditPlanner()

    @Test
    fun `a gaming edit asked for 10 minutes of a 4-minute match still picks the fights`() {
        val request = EditRequest(ProjectType.Gaming, AspectRatio.Landscape, targetSeconds = 600)
        val decision = planner.plan(gameplay(), request)
        val out = decision.plan.outputSeconds
        assertTrue(out < duration * EditPlanner.MAX_REEL_SHARE, "kept $out s of $duration s")
        val kept = decision.plan.clips.map { it.source }
        for (fight in fights) {
            assertTrue(kept.any { it.start <= fight.start + 1 && it.end >= fight.endInclusive - 1 }, "fight $fight missing from $kept")
        }
    }

    @Test
    fun `a length written in the prompt is still followed`() {
        val request = EditRequest(ProjectType.Gaming, AspectRatio.Landscape, targetSeconds = 600, brief = "make it 3 minutes")
        val decision = planner.plan(gameplay(), request)
        assertTrue(decision.plan.outputSeconds > 150, "kept ${decision.plan.outputSeconds} s")
    }

    @Test
    fun `game sound heard as words gives no captions`() {
        // Agent voice lines and gunfire: a few unsure words, each on its own.
        val noise = listOf(
            Word(20.0, 20.4, "Watch", 0.42), Word(61.0, 61.3, "four", 0.6), Word(95.0, 95.5, "out!", 0.7),
            Word(171.0, 171.4, "-4-", 0.3), Word(200.0, 200.4, "Go.", 0.9),
        )
        val request = EditRequest(ProjectType.Gaming, AspectRatio.Landscape, captions = true)
        val decision = planner.plan(gameplay(noise), request)
        assertTrue(decision.plan.captions.isEmpty(), decision.plan.captions.toString())
    }

    @Test
    fun `real commentary over gameplay keeps its captions`() {
        val talk = "okay one more push here lets go".split(" ").mapIndexed { i, t ->
            Word(60.0 + i * 0.5, 60.4 + i * 0.5, t, 0.85)
        } + Word(130.0, 130.3, "boom", 0.3)
        val request = EditRequest(ProjectType.Gaming, AspectRatio.Landscape, captions = true)
        val decision = planner.plan(gameplay(talk), request)
        val said = decision.plan.captions.flatMap { c -> c.words.map { it.bare } }
        assertTrue("push" in said, said.toString())
        assertTrue("boom" !in said, said.toString())
    }

    @Test
    fun `gunshots are counted from tenth-of-a-second sound`() {
        // 2 s of steady game sound with two shots, at 0.6 s and 1.6 s.
        val lines = (0 until 20).flatMap { j ->
            val t = j / 10.0
            val db = if (j == 6 || j == 16) -10.0 else -30.0
            listOf(
                "[Parsed_ametadata_4 @ 0x2] frame:$j pts:${j * 1600} pts_time:$t",
                "[Parsed_ametadata_4 @ 0x2] lavfi.astats.Overall.RMS_level=$db",
            )
        }
        val (loud, _, bursts) = MediaAnalyzer.parseSignals(lines, 2.0, 0.5, 0.1)
        assertEquals(listOf(0.0, 1.0, 0.0, 1.0), bursts.values.take(4))
        // Loudness of a half second is the energy average of its five tenths.
        assertTrue(loud.values[1] > -20 && loud.values[1] < -15, loud.values.toString())
        assertEquals(-30.0, loud.values[0], 0.001)
    }
}
