package com.clipforge.server.engine.vision

import com.clipforge.server.engine.VideoInfo
import com.clipforge.server.video.runProgramStreaming
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import java.io.EOFException
import java.io.InputStream
import java.nio.file.Path
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Looks at the video piece by piece: a few frames a second (copies 1280 px on the long side)
 * come out of FFmpeg, and for each one it measures brightness and sharpness and, with an
 * [ObjectDetector], finds the objects in it (also small, far-away ones, with [TiledDetector]) and
 * whether the picture is turned sideways.
 *
 * Each frame stands for the piece of video around it (half a second at 2 frames a second).
 */
class SceneAnalyzer(
    private val ffmpeg: String = "ffmpeg",
    private val detector: ObjectDetector? = null,
    /** Shown in logs and saved with the result, e.g. "yolox_s". */
    private val detectorName: String? = null,
) {
    private val tiled = detector?.let { TiledDetector(it) }

    suspend fun analyze(input: Path, info: VideoInfo, onProgress: suspend (Double) -> Unit = {}): SceneTimeline {
        if (info.width <= 0 || info.height <= 0 || info.duration <= 0) return SceneTimeline.Empty
        val rate = rateFor(info.duration)
        val (w, h) = frameSize(info.width, info.height)
        val frames = mutableListOf<Pair<Double, FrameLook>>()
        val command = listOf(
            ffmpeg, "-hide_banner", "-nostdin", "-loglevel", "error", "-i", input.toString(),
            "-an", "-sn", "-vf", "fps=$rate,scale=$w:$h:flags=bilinear", "-f", "rawvideo", "-pix_fmt", "rgb24", "pipe:1",
        )
        runProgramStreaming(command, MISSING_FFMPEG, "Couldn't look at the video's pictures.") { stream ->
            val bytes = ByteArray(w * h * 3)
            var index = 0
            var previous: Frame? = null
            while (readFully(stream, bytes)) {
                currentCoroutineContext().ensureActive()
                val time = index / rate
                val frame = Frame(w, h, bytes.copyOf())
                frames += time to look(frame).copy(corner = FrameStats.cornerChange(previous, frame))
                previous = frame
                index++
                onProgress((time / info.duration).coerceIn(0.0, 1.0))
            }
        }
        onProgress(1.0)
        return SceneTimeline(toChunks(frames, rate, info.duration), if (detector != null) detectorName else null)
    }

    /**
     * Looks at the pictures FFmpeg already saved while measuring sound and motion (see
     * [framesFor]): one decode of the video instead of two, which matters for 4K phone videos.
     */
    suspend fun analyzeFrames(frames: FrameFiles, duration: Double, onProgress: suspend (Double) -> Unit = {}): SceneTimeline {
        val files = frames.directory.toFile().listFiles { f -> f.name.endsWith(".jpg") }.orEmpty().sortedBy { it.name }
        val looks = mutableListOf<Pair<Double, FrameLook>>()
        var previous: Frame? = null
        for ((index, file) in files.withIndex()) {
            currentCoroutineContext().ensureActive()
            val frame = readJpeg(file) ?: continue
            val time = index / frames.rate
            val look = look(frame).copy(corner = FrameStats.cornerChange(previous, frame))
            previous = frame
            looks += time to look
            // Someone may be watching this edit live: the picture (the right way up) and what's in it.
            com.clipforge.server.engine.liveState()?.let { live ->
                val picture = if (!live.wantsFrame()) null else if (look.turn == 0) frame else frame.rotated(look.turn == 1)
                live.frame(time, 1 / frames.rate, picture, look.objects, look.sidewaysVote, look.brightness)
            }
            file.delete()
            onProgress((time / duration).coerceIn(0.0, 1.0))
        }
        frames.directory.toFile().delete()
        onProgress(1.0)
        return SceneTimeline(toChunks(looks, frames.rate, duration), if (detector != null) detectorName else null)
    }

    /** What one frame shows. */
    data class FrameLook(
        val objects: List<Detection>,
        val brightness: Double,
        val sharpness: Double,
        val sidewaysVote: Boolean,
        /** How the picture was turned to find [objects]: 0 as recorded, 1 a quarter turn clockwise, -1 anticlockwise. */
        val turn: Int = 0,
        /** See [FrameStats.cornerChange]. */
        val corner: Double = 0.0,
    )

    fun look(frame: Frame): FrameLook {
        val brightness = FrameStats.brightness(frame)
        val sharpness = FrameStats.sharpness(frame)
        val d = detector ?: return FrameLook(emptyList(), brightness, sharpness, false)
        val tiles = tiled!!
        // Which way up the picture is: decided on the whole frame (quick).
        val upright = d.detect(frame)
        val uprightScore = orientationScore(upright)
        // Clearly upright (several confident things found): no need to try other turns.
        if (uprightScore >= CLEARLY_UPRIGHT) return FrameLook(tiles.detect(frame, upright), brightness, sharpness, false)
        // Hardly anything found: maybe the picture is turned. Try both quarter turns.
        val turns = listOf(true, false).map { cw -> Triple(cw, frame.rotated(cw), null as List<Detection>?) }
            .map { (cw, f, _) -> Triple(cw, f, d.detect(f)) }
        val turned = turns.maxByOrNull { orientationScore(it.third!!) }!!
        val turnedScore = orientationScore(turned.third!!)
        val sideways = turnedScore >= MIN_TURNED_SCORE && turnedScore >= uprightScore * 2 + 0.3
        // Then the objects, small ones included, in the picture the right way up.
        val objects = if (sideways) tiles.detect(turned.second, turned.third!!) else tiles.detect(frame, upright)
        return FrameLook(objects, brightness, sharpness, sideways, if (!sideways) 0 else if (turned.first) 1 else -1)
    }

    /** Frames → pieces. Sideways only counts when most frames over 1.5 s agree (no flicker). */
    fun toChunks(frames: List<Pair<Double, FrameLook>>, rate: Double, duration: Double): List<SceneChunk> {
        val half = 0.5 / rate
        val window = max(1, (SIDEWAYS_SECONDS * rate).roundToInt())
        val votes = frames.map { it.second.sidewaysVote }
        val sideways = votes.indices.map { i ->
            // The 1.5 s around this frame (shifted inwards at the start and end of the video).
            if (votes.size < window) return@map false
            val from = (i - window / 2).coerceIn(0, votes.size - window)
            val around = votes.subList(from, from + window)
            around.count { it } * 2 > around.size && votes[i]
        }
        // Fill single gaps inside a sideways stretch.
        val filled = sideways.indices.map { i -> sideways[i] || (i in 1 until sideways.size - 1 && sideways[i - 1] && sideways[i + 1]) }
        // A kind seen in a single half second only, with nothing like it just before or after, is
        // usually a mistake (a "knife" for a moment); it has to show up in two pieces in a row.
        val labels = frames.map { (_, look) -> look.objects.map { it.label }.toSet() }
        fun steady(i: Int, label: String) = labels.size == 1 ||
            (i > 0 && label in labels[i - 1]) || (i < labels.size - 1 && label in labels[i + 1])
        return frames.mapIndexed { i, (time, look) ->
            SceneChunk(
                start = max(0.0, time - half),
                // The last piece runs to the end of the video, so every second is covered.
                end = if (i == frames.size - 1) max(duration, time) else minOf(duration, time + half),
                objects = look.objects.filter { steady(i, it.label) }.groupBy { it.label }.map { (label, all) ->
                    SeenObject(label, (all.maxOf { it.confidence } * 100).roundToInt() / 100.0, all.size)
                }.sortedByDescending { it.confidence },
                brightness = (look.brightness * 1000).roundToInt() / 1000.0,
                sharpness = (look.sharpness * 10).roundToInt() / 10.0,
                sideways = filled[i],
                corner = (look.corner * 1000).roundToInt() / 1000.0,
            )
        }
    }

    companion object {
        /** Where and how big the pictures for [analyzeFrames] are saved. */
        fun framesFor(info: VideoInfo, workDir: Path): FrameFiles {
            val (w, h) = frameSize(info.width, info.height)
            return FrameFiles(workDir.resolve("frames"), w, h, rateFor(info.duration))
        }

        fun readJpeg(file: java.io.File): Frame? {
            val image = javax.imageio.ImageIO.read(file) ?: return null
            val w = image.width
            val h = image.height
            val pixels = image.getRGB(0, 0, w, h, null, 0, w)
            val rgb = ByteArray(w * h * 3)
            for (i in pixels.indices) {
                val p = pixels[i]
                rgb[i * 3] = (p shr 16).toByte(); rgb[i * 3 + 1] = (p shr 8).toByte(); rgb[i * 3 + 2] = p.toByte()
            }
            return Frame(w, h, rgb)
        }

        const val MISSING_FFMPEG = "The video tools (FFmpeg) aren't installed on the server."

        /** Enough confidently-found things that the picture is surely the right way up. */
        private const val CLEARLY_UPRIGHT = 1.2
        private const val MIN_TURNED_SCORE = 0.8
        private const val SIDEWAYS_SECONDS = 1.5

        /** Frames looked at per second: 2 for short videos, fewer for long ones (it's slower). */
        fun rateFor(duration: Double): Double = when {
            duration <= 180 -> 2.0
            duration <= 900 -> 1.0
            else -> 0.5
        }

        /**
         * 1280 px on the long side (so far-away things are big enough in the tiles), even numbers
         * (what FFmpeg's scaler likes).
         */
        fun frameSize(width: Int, height: Int, longSide: Int = 1280): Pair<Int, Int> {
            val scale = longSide.toDouble() / max(width, height)
            fun even(v: Double) = max(2, (v / 2).roundToInt() * 2)
            return even(width * minOf(1.0, scale)) to even(height * minOf(1.0, scale))
        }

        /**
         * How strongly the found things say "this is the right way up". Things that have a top and
         * a bottom (people, vehicles, animals, furniture) count; the model rarely finds them when
         * they're lying on their side.
         */
        fun orientationScore(found: List<Detection>): Double = found.sumOf { it.confidence }

        private fun readFully(stream: InputStream, into: ByteArray): Boolean {
            var read = 0
            while (read < into.size) {
                val n = stream.read(into, read, into.size - read)
                if (n < 0) {
                    if (read == 0) return false
                    throw EOFException("frame cut short")
                }
                read += n
            }
            return true
        }
    }
}

/** Small pictures of the video saved as JPEG files: frame_00001.jpg, … [rate] per second. */
data class FrameFiles(val directory: Path, val width: Int, val height: Int, val rate: Double) {
    val pattern: String get() = directory.resolve("frame_%05d.jpg").toString()
}
