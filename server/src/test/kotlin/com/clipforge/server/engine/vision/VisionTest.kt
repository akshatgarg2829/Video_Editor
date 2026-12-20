package com.clipforge.server.engine.vision

import com.clipforge.server.engine.Analysis
import com.clipforge.server.engine.EditPlanner
import com.clipforge.server.engine.EditRequest
import com.clipforge.server.engine.Timeline
import com.clipforge.server.engine.VideoInfo
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VisionTest {
    private fun frame(w: Int = 64, h: Int = 48, pixel: (Int, Int) -> Int): Frame {
        val rgb = ByteArray(w * h * 3)
        for (y in 0 until h) for (x in 0 until w) {
            val v = pixel(x, y).coerceIn(0, 255).toByte()
            val i = (y * w + x) * 3
            rgb[i] = v; rgb[i + 1] = v; rgb[i + 2] = v
        }
        return Frame(w, h, rgb)
    }

    @Test
    fun `brightness and sharpness tell a dark, a flat and a detailed picture apart`() {
        val dark = frame { _, _ -> 10 }
        val checker = frame { x, y -> if ((x + y) % 2 == 0) 220 else 30 }
        val smooth = frame { x, _ -> 60 + x * 2 }
        assertTrue(FrameStats.brightness(dark) < 0.05)
        assertTrue(FrameStats.brightness(checker) in 0.4..0.6)
        assertTrue(FrameStats.sharpness(checker) > 100 * (FrameStats.sharpness(smooth) + 1))
    }

    @Test
    fun `a frame turns a quarter turn both ways`() {
        val f = frame(3, 2) { x, y -> y * 3 + x } // 0 1 2 / 3 4 5
        val cw = f.rotated(true)
        assertEquals(2 to 3, cw.width to cw.height)
        // Clockwise: the bottom-left pixel (3) comes to the top-left.
        assertEquals(listOf(3, 0, 4, 1, 5, 2), (0 until 6).map { cw.rgb[it * 3].toInt() })
        val back = cw.rotated(false)
        assertEquals((0 until 6).toList(), (0 until 6).map { back.rgb[it * 3].toInt() })
    }

    @Test
    fun `YOLOX output is decoded into labelled boxes and duplicates merged`() {
        val size = 64 // grids of 8, 4 and 2 cells
        val rows = (8 * 8 + 4 * 4 + 2 * 2)
        val raw = Array(rows) { FloatArray(85) }
        fun box(row: Int, cls: Int, score: Float) {
            raw[row][0] = 0.5f; raw[row][1] = 0.5f; raw[row][2] = 0f; raw[row][3] = 0f
            raw[row][4] = 1f; raw[row][5 + cls] = score
        }
        box(9, 3, 0.9f)   // a motorcycle on the 8 px grid at cell (1, 1)
        box(10, 3, 0.6f)  // the same motorcycle again, one cell over: overlaps → merged? (small boxes: no)
        box(64, 0, 0.8f)  // a person on the 16 px grid at cell (0, 0)
        box(70, 2, 0.2f)  // a car, too unsure
        val found = YoloxDetector.decode(raw, size, ratio = 1.0, width = 64, height = 64, minConfidence = 0.35)
        assertEquals(setOf("motorcycle", "person"), found.map { it.label }.toSet())
        assertTrue(found.none { it.label == "car" })
        val bike = found.filter { it.label == "motorcycle" }.maxBy { it.confidence }
        assertEquals((8 + 4) / 64.0, (bike.x1 + bike.x2) / 2, 1e-6) // centre of cell (1,1) at stride 8
        // Two near-identical boxes for the same thing become one.
        val twins = listOf(Detection("car", 0.9, 0.1, 0.1, 0.5, 0.5), Detection("car", 0.7, 0.12, 0.1, 0.52, 0.5), Detection("person", 0.8, 0.6, 0.1, 0.8, 0.5))
        assertEquals(listOf("car" to 0.9, "person" to 0.8), YoloxDetector.nonMaxSuppression(twins, 0.45).map { it.label to it.confidence })
    }

    @Test
    fun `one thing gets one name even when the model wavers between two`() {
        val suv = listOf(
            Detection("car", 0.79, 0.50, 0.20, 0.60, 0.40),
            Detection("truck", 0.44, 0.505, 0.20, 0.60, 0.41), // the same SUV, less sure
            Detection("person", 0.6, 0.52, 0.22, 0.56, 0.35),   // someone in front of it: a different thing
        )
        assertEquals(listOf("car", "person"), YoloxDetector.nonMaxSuppression(suv, 0.45).map { it.label })
    }

    @Test
    fun `a kind seen for a single moment only is dropped as a mistake`() {
        val frames = (0 until 6).map { i ->
            val things = mutableListOf(Detection("car", 0.8, 0.0, 0.0, 0.1, 0.1))
            if (i == 2) things += Detection("knife", 0.5, 0.2, 0.2, 0.3, 0.3)
            if (i == 4 || i == 5) things += Detection("motorcycle", 0.7, 0.5, 0.5, 0.6, 0.6)
            i * 0.5 to SceneAnalyzer.FrameLook(things, 0.5, 100.0, false)
        }
        val chunks = SceneAnalyzer(detector = null).toChunks(frames, 2.0, 3.0)
        assertTrue(chunks.none { it.has("knife") })
        assertEquals(listOf(false, false, false, false, true, true), chunks.map { it.has("motorcycle") })
        assertTrue(chunks.all { it.has("car") })
    }

    @Test
    fun `tiles cover a tall frame with overlap, and finds in a tile land in the right place`() {
        // A 720×1280 portrait frame: three 720 px squares down its length.
        val tiles = TiledDetector.tiles(720, 1280, 0.25)
        assertEquals(listOf(Triple(0, 0, 720), Triple(0, 280, 720), Triple(0, 560, 720)), tiles)
        assertEquals(listOf(Triple(0, 0, 720), Triple(280, 0, 720), Triple(560, 0, 720)), TiledDetector.tiles(1280, 720, 0.25))
        assertTrue(TiledDetector.tiles(700, 640, 0.25).isEmpty()) // already about square

        // A fake model that only "sees" a bike when it is big enough: in a tile, not in the whole frame.
        val frame = Frame(720, 1280, ByteArray(720 * 1280 * 3))
        val fake = ObjectDetector { f ->
            if (f.width == 720 && f.height == 720) listOf(Detection("motorcycle", 0.7, 0.4, 0.4, 0.5, 0.5)) else emptyList()
        }
        val found = TiledDetector(fake).detect(frame)
        // Each tile reports the same spot of its own square; three different places in the frame.
        assertEquals(3, found.count { it.label == "motorcycle" })
        val first = found.minBy { it.y1 }
        assertEquals(0.4 * 720 / 1280, first.y1, 1e-6)
        assertEquals(0.4, first.x1, 1e-6)
    }

    @Test
    fun `a thing cut by a tile edge is kept once`() {
        val whole = Detection("person", 0.8, 0.10, 0.10, 0.20, 0.40)
        val part = Detection("person", 0.6, 0.11, 0.10, 0.19, 0.25) // the top half, from a tile
        assertEquals(listOf(whole), TiledDetector.mergeContained(listOf(part, whole)))
    }

    @Test
    fun `the detector input is the picture in blue-green-red planes on grey`() {
        val f = Frame(2, 1, byteArrayOf(10, 20, 30, 40, 50, 60))
        val input = YoloxDetector.letterbox(f, 4, ratio = 2.0)
        val plane = 16
        assertEquals(30f, input[0])            // blue of the first pixel
        assertEquals(20f, input[plane])        // green
        assertEquals(10f, input[2 * plane])    // red
        assertEquals(60f, input[2])            // blue of the second pixel (scaled ×2)
        assertEquals(114f, input[3 * 4 - 1])   // below the picture: grey
    }

    private fun look(objects: Int, sideways: Boolean = false, brightness: Double = 0.5, sharpness: Double = 100.0) =
        SceneAnalyzer.FrameLook(List(objects) { Detection("car", 0.8, 0.0, 0.0, 0.1, 0.1) }, brightness, sharpness, sideways)

    @Test
    fun `sideways counts only when it lasts, and objects are grouped per piece`() {
        // 2 frames a second: upright for 3 s, sideways for 3 s, one stray sideways vote early on.
        val votes = List(12) { it >= 6 || it == 1 }
        val frames = votes.mapIndexed { i, v -> i * 0.5 to look(2, v) }
        val chunks = SceneAnalyzer(detector = null).toChunks(frames, 2.0, 6.0)
        assertEquals(List(12) { it >= 6 }, chunks.map { it.sideways })
        assertEquals(listOf(SeenObject("car", 0.8, 2)), chunks.first().objects)
        assertEquals(0.0, chunks.first().start); assertEquals(0.25, chunks.first().end)
        assertEquals(6.0, chunks.last().end)
    }

    private fun timeline(vararg pieces: Pair<Double, Double>, sideways: Set<Int> = emptySet()) = SceneTimeline(
        pieces.mapIndexed { i, (b, s) -> SceneChunk(i * 0.5, i * 0.5 + 0.5, brightness = b, sharpness = s, sideways = i in sideways) },
    )

    @Test
    fun `dark, blurry and sideways stretches of a second or more are bad shots`() {
        val ok = 0.5 to 200.0
        val pieces = Array(20) { ok }
        pieces[2] = 0.03 to 5.0                                  // half a second dark: too short to matter
        for (i in 6..8) pieces[i] = 0.05 to 10.0                  // 1.5 s pointing at a dark desk
        for (i in 12..13) pieces[i] = 0.5 to 20.0                 // 1 s of whip-pan blur
        val bad = ShotQuality.badShots(timeline(*pieces, sideways = setOf(16, 17, 18)))
        assertEquals(
            listOf(Triple(3.0, 4.5, ShotProblem.Dark), Triple(6.0, 7.0, ShotProblem.Blurry), Triple(8.0, 9.5, ShotProblem.Sideways)),
            bad.map { Triple(it.start, it.end, it.problem) },
        )
        // A night video: everything is dim, nothing is "too dark" against the rest.
        assertTrue(ShotQuality.badShots(timeline(*Array(10) { 0.1 to 50.0 })).isEmpty())
    }

    @Test
    fun `the edit cuts bad shots and says so, unless that would leave too little`() {
        val n = 41
        val scenes = timeline(*Array(40) { i -> if (i in 10..17) 0.03 to 5.0 else 0.5 to 200.0 })
        val analysis = Analysis(
            VideoInfo(20.0, 1080, 1920, true), Timeline(0.5, List(n) { -20.0 }), Timeline(0.5, List(n) { 0.05 }),
            emptyList(), emptyList(), emptyList(), "en", scenes = scenes.copy(detector = "yolox_s"),
        )
        val decision = EditPlanner().plan(analysis, EditRequest(ProjectType.YouTube, AspectRatio.Portrait))
        val kept = decision.plan.clips.map { it.source }
        assertTrue(kept.none { it.start < 8.9 && it.end > 5.1 }, kept.toString())
        assertEquals(16.0, decision.plan.outputSeconds, 0.3)
        assertTrue(decision.summary.actions.any { it == "Cut 0:04 of shots that were too dark." }, decision.summary.actions.toString())

        // A video that's mostly dark: keep it (the edit would be almost empty), and say why.
        val mostlyDark = analysis.copy(scenes = timeline(*Array(40) { i -> if (i < 30) 0.03 to 5.0 else 0.5 to 200.0 }))
        val kept2 = EditPlanner().plan(mostlyDark, EditRequest(ProjectType.YouTube, AspectRatio.Portrait))
        assertEquals(20.0, kept2.plan.outputSeconds, 0.3)
        assertTrue(kept2.summary.actions.any { it.startsWith("Kept 0:15 of dark") }, kept2.summary.actions.toString())
        assertFalse(kept2.summary.actions.any { it.startsWith("Cut 0:15") })
    }

    @Test
    fun `half a second left between two dark shots is dropped too`() {
        val n = 41
        // Dark 10–12 s and 12.5–14 s, with half a second of picture between them.
        val pieces = Array(40) { i -> if (i in 20..23 || i in 25..27) 0.03 to 5.0 else 0.5 to 200.0 }
        val analysis = Analysis(
            VideoInfo(20.0, 1080, 1920, true), Timeline(0.5, List(n) { -20.0 }), Timeline(0.5, List(n) { 0.05 }),
            emptyList(), emptyList(), emptyList(), "en", scenes = timeline(*pieces),
        )
        val kept = EditPlanner().plan(analysis, EditRequest(ProjectType.YouTube, AspectRatio.Portrait)).plan.clips.map { it.source }
        assertTrue(kept.none { it.end > 10.1 && it.start < 13.9 }, kept.toString())
    }

    @Test
    fun `objects seen are listed with their screen time`() {
        val tl = SceneTimeline(
            listOf(
                SceneChunk(0.0, 0.5, listOf(SeenObject("car", 0.9, 2), SeenObject("person", 0.7))),
                SceneChunk(0.5, 1.0, listOf(SeenObject("car", 0.8))),
                SceneChunk(1.0, 1.5, listOf(SeenObject("motorcycle", 0.6))),
                SceneChunk(1.5, 2.0, listOf(SeenObject("motorcycle", 0.6))),
            ),
        )
        assertEquals(listOf("car" to 1.0, "motorcycle" to 1.0, "person" to 0.5), tl.labelSeconds())
        assertEquals(listOf(1.0..2.0), tl.spansWith(setOf("motorcycle", "bicycle")))
    }
}
