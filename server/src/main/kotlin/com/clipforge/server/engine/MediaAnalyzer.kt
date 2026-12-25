package com.clipforge.server.engine

import com.clipforge.server.video.EditPlan
import com.clipforge.server.video.Segment
import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.runProgram
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.file.Path

/**
 * Measures a video, step 1 of the engine. One FFmpeg pass reads the whole file once and reports,
 * every half second, how loud it is and how much the picture changes; at the same time it finds
 * the quiet stretches. Then speech-to-text writes down every word with its timing.
 *
 * These signals are what the planner uses to tell a highlight (loud, busy, someone shouting
 * "let's go") from dead time (quiet, still, nobody talking).
 */
class MediaAnalyzer(
    private val ffmpeg: String = "ffmpeg",
    private val ffprobe: String = "ffprobe",
    /** Speech-to-text, or null when it isn't set up (then there are no words). */
    private val speech: SpeechRecognizer? = null,
    /** Looks at the pictures (objects, dark/blurry/sideways shots); null in tests that don't need it. */
    private val scenes: com.clipforge.server.engine.vision.SceneAnalyzer? = null,
) {
    suspend fun analyze(
        input: Path,
        workDir: Path,
        language: String?,
        wantFillers: Boolean,
        onProgress: suspend (ProcessingPart, Double) -> Unit,
    ): Analysis {
        val info = probe(input)
        val live = liveState()
        live?.footage(info.duration)
        live?.log("Footage: ${Summarizer.clock(info.duration)}, ${info.width}×${info.height}${if (info.hasAudio) "" else ", no sound"}")
        live?.log("Measuring sound and motion" + if (scenes != null) ", and saving pictures to look at" else "")
        // One decode of the video gives both the sound/motion signals and small pictures to look at.
        val frames = if (scenes != null && info.width > 0) com.clipforge.server.engine.vision.SceneAnalyzer.framesFor(info, workDir) else null
        val signals = measureSignals(input, info, frames) { onProgress(ProcessingPart.Signals, it) }
        live?.log("Sound measured: ${signals.silences.size} silences, ${signals.sceneCuts.size} scene changes, ${signals.bursts.values.sum().toInt()} sudden sounds")
        if (frames != null) live?.log("Looking at the pictures (${frames.rate.let { if (it >= 1) "${it.toInt()} a second" else "1 every ${(1 / it).toInt()} s" }})")
        val pictures = if (scenes != null && frames != null) {
            try {
                scenes.analyzeFrames(frames, info.duration) { onProgress(ProcessingPart.Pictures, it) }
            } catch (e: VideoProcessingException) {
                // Like speech-to-text, a bonus: the edit still works without it.
                org.slf4j.LoggerFactory.getLogger(MediaAnalyzer::class.java).warn("No scene detection: {}", e.message)
                com.clipforge.server.engine.vision.SceneTimeline.Empty
            }
        } else {
            com.clipforge.server.engine.vision.SceneTimeline.Empty
        }
        if (!pictures.isEmpty) {
            live?.log("Seen: " + pictures.labelSeconds().take(5).joinToString { "${it.first} ${it.second.toInt()} s" }.ifEmpty { "nothing recognised" })
        }
        if (speech != null && info.hasAudio) live?.log("Listening for speech (Whisper)")
        val transcript = if (speech != null && info.hasAudio) {
            try {
                speech.recognize(input, workDir, language, wantFillers) { onProgress(ProcessingPart.Speech, it) }
            } catch (e: VideoProcessingException) {
                // Speech-to-text is a bonus: the edit still works from sound and picture alone.
                org.slf4j.LoggerFactory.getLogger(MediaAnalyzer::class.java).warn("No speech-to-text: {}", e.message)
                SpeechResult(emptyList(), "und")
            }
        } else {
            SpeechResult(emptyList(), "und")
        }
        onProgress(ProcessingPart.Speech, 1.0)
        return Analysis(
            info = info,
            loudness = signals.loudness,
            motion = signals.motion,
            silences = signals.silences,
            sceneCuts = signals.sceneCuts,
            words = transcript.words,
            language = transcript.language,
            bursts = signals.bursts,
            scenes = pictures,
            laughs = transcript.laughs,
        )
    }

    /** `ffprobe` answers in JSON: the duration, and each stream's type and size. */
    suspend fun probe(file: Path): VideoInfo {
        val output = StringBuilder()
        runProgram(
            listOf(ffprobe, "-v", "error", "-show_entries", "format=duration,format_name:stream=codec_type,width,height:stream_side_data=rotation", "-of", "json", file.toString()),
            missingMessage = MISSING_FFMPEG,
            failedMessage = "This file doesn't look like a video we can read.",
        ) { output.appendLine(it) }
        return parseProbe(output.toString())
    }

    private data class Signals(val loudness: Timeline, val motion: Timeline, val silences: List<Segment>, val sceneCuts: List<Double>, val bursts: Timeline)

    private suspend fun measureSignals(
        input: Path,
        info: VideoInfo,
        frames: com.clipforge.server.engine.vision.FrameFiles?,
        onProgress: suspend (Double) -> Unit,
    ): Signals {
        val step = STEP_SECONDS
        val audio = "[0:a]silencedetect=noise=${EditPlan.SILENCE_THRESHOLD_DB}dB:d=${EditPlan.MIN_SILENCE_SECONDS}," +
            "aresample=16000,asetnsamples=n=${(16000 * AUDIO_STEP_SECONDS).toInt()}:p=0," +
            "astats=metadata=1:reset=1,ametadata=mode=print:key=lavfi.astats.Overall.RMS_level[a]"
        val motion = "scale=96:-2,select='gte(scene\\,0)',metadata=mode=print:key=lavfi.scene_score[v]"
        val video = if (frames == null) {
            "[0:v]fps=${(1 / step).toInt()},$motion"
        } else {
            // Also small JPEG pictures for scene detection (FrameFiles), from the same decode.
            frames.directory.toFile().mkdirs()
            "[0:v]fps=${(1 / step).toInt()},split=2[mv][pv];[mv]$motion;[pv]fps=${frames.rate},scale=${frames.width}:${frames.height}:flags=bilinear[pic]"
        }
        val graph = if (info.hasAudio) "$audio;$video" else video
        val command = buildList {
            addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-i", input.toString(), "-filter_complex", graph))
            if (info.hasAudio) addAll(listOf("-map", "[a]", "-f", "null", "-"))
            addAll(listOf("-map", "[v]", "-f", "null", "-"))
            if (frames != null) addAll(listOf("-map", "[pic]", "-q:v", "3", "-f", "image2", frames.pattern))
            addAll(listOf("-progress", "pipe:1"))
        }
        val lines = ArrayList<String>()
        runProgram(command, missingMessage = MISSING_FFMPEG, failedMessage = "Couldn't analyse this video.") { line ->
            if (line.startsWith("out_time_us=")) {
                line.substringAfter('=').toLongOrNull()?.takeIf { it >= 0 }?.let { onProgress(it / 1_000_000.0 / info.duration) }
            } else if ("lavfi." in line || "pts_time" in line || "silence_" in line) {
                lines += line
            }
        }
        val parsed = parseSignals(lines, info.duration, step, AUDIO_STEP_SECONDS)
        return Signals(parsed.first, parsed.second, EditPlan.parseSilences(lines.joinToString("\n"), info.duration), sceneCutsFrom(parsed.second), parsed.third)
    }

    companion object {
        const val STEP_SECONDS = 0.5

        /** Sound is measured every tenth of a second, fine enough to hear single gunshots. */
        const val AUDIO_STEP_SECONDS = 0.1

        /** A burst: this many dB louder than the second before it, and not quiet itself. */
        // A shot is at least this much louder than the second before it, and than the video's usual
        // level. With game music or commentary mixed in, shots are often only 6–9 dB above the rest.
        private const val BURST_JUMP_DB = 6.0
        private const val BURST_ABOVE_USUAL_DB = 6.0
        private const val BURST_MIN_DB = -40.0
        const val MISSING_FFMPEG = "The video tools (FFmpeg) aren't installed on the server."

        /** Container formats that point at other files or addresses instead of holding the video. */
        val PLAYLIST_FORMATS = setOf("hls", "applehttp", "dash", "concat", "ffconcat", "sdp", "rtsp", "rtp", "tee", "lavfi")

        /** A picture change bigger than this between half-second frames is a new scene. */
        private const val SCENE_THRESHOLD = 0.3

        fun parseProbe(json: String): VideoInfo {
            val root = try {
                Json.parseToJsonElement(json).jsonObject
            } catch (e: Exception) {
                throw VideoProcessingException("This file doesn't look like a video we can read.", e)
            }
            // A "video" that is really a playlist (HLS, DASH, ffconcat…) makes FFmpeg open the files or
            // addresses listed inside it, which could put files from this server into someone's edit.
            // Uploads must be real video files, so these are refused outright.
            val formats = root["format"]?.jsonObject?.get("format_name")?.jsonPrimitive?.contentOrNull.orEmpty().split(',')
            if (formats.any { it.trim() in PLAYLIST_FORMATS }) throw VideoProcessingException("This file isn't a video we can read.")
            val duration = root["format"]?.jsonObject?.get("duration")?.jsonPrimitive?.doubleOrNull
                ?: throw VideoProcessingException("Couldn't tell how long this video is.")
            val streams = root["streams"]?.jsonArray.orEmpty().map { it.jsonObject }
            val video = streams.firstOrNull { it["codec_type"]?.jsonPrimitive?.contentOrNull == "video" }
                ?: throw VideoProcessingException("This file has no video in it.")
            var width = video["width"]?.jsonPrimitive?.intOrNull ?: 1920
            var height = video["height"]?.jsonPrimitive?.intOrNull ?: 1080
            // Phones store portrait video as landscape plus "rotate 90°"; FFmpeg turns it upright.
            val rotation = video["side_data_list"]?.jsonArray.orEmpty()
                .firstNotNullOfOrNull { it.jsonObject["rotation"]?.jsonPrimitive?.intOrNull } ?: 0
            if (rotation % 180 != 0) width = height.also { height = width }
            val hasAudio = streams.any { it["codec_type"]?.jsonPrimitive?.contentOrNull == "audio" }
            return VideoInfo(duration, width, height, hasAudio)
        }

        /**
         * Reads the printed measurements. Audio and video lines come from two different filters
         * (`ametadata` and `metadata`), each value following its own "pts_time" line.
         * Sound comes every [audioStep] seconds; it's combined into one loudness per [step] (the
         * same as measuring the whole step) and also counted for bursts.
         * Returns (loudness in dB, motion 0–1, bursts), one value per [step].
         */
        fun parseSignals(lines: List<String>, duration: Double, step: Double, audioStep: Double = step): Triple<Timeline, Timeline, Timeline> {
            val count = (duration / step).toInt() + 1
            val fineCount = (duration / audioStep).toInt() + 1
            val fine = DoubleArray(fineCount) { -90.0 }
            val heard = BooleanArray(fineCount)
            val motion = DoubleArray(count)
            var audioTime = 0.0
            var videoTime = 0.0
            for (line in lines) {
                val isAudio = "Parsed_ametadata" in line
                val time = Regex("pts_time:([0-9.]+)").find(line)?.groupValues?.get(1)?.toDoubleOrNull()
                if (time != null) {
                    if (isAudio) audioTime = time else videoTime = time
                    continue
                }
                if ("RMS_level=" in line) {
                    val value = line.substringAfter("RMS_level=").trim()
                    val db = if (value.startsWith("-inf")) -90.0 else value.toDoubleOrNull() ?: continue
                    val i = ((audioTime + audioStep / 10) / audioStep).toInt()
                    if (i in 0 until fineCount) { fine[i] = db.coerceIn(-90.0, 0.0); heard[i] = true }
                } else if ("scene_score=" in line) {
                    val i = (videoTime / step).toInt()
                    val v = line.substringAfter("scene_score=").trim().toDoubleOrNull() ?: continue
                    if (i in 0 until count) motion[i] = v.coerceIn(0.0, 1.0)
                }
            }
            // Loudness per step: the energy average of the fine values inside it.
            val loud = DoubleArray(count) { -60.0 }
            val bursts = DoubleArray(count)
            val per = maxOf(1, Math.round(step / audioStep).toInt())
            for (i in 0 until count) {
                val inside = (i * per until minOf(fineCount, (i + 1) * per)).filter { heard[it] }
                if (inside.isEmpty()) continue
                if (inside.size == 1) { loud[i] = fine[inside[0]]; continue }
                val energy = inside.map { Math.pow(10.0, fine[it] / 10) }.average()
                loud[i] = if (energy <= 1e-9) -90.0 else (10 * kotlin.math.log10(energy)).coerceIn(-90.0, 0.0)
            }
            if (per > 1) {
                val window = (1.0 / audioStep).toInt()
                val audible = (0 until fineCount).filter { heard[it] && fine[it] > -60 }.map { fine[it] }.sorted()
                val usual = if (audible.isEmpty()) -30.0 else audible[audible.size / 2]
                for (j in 1 until fineCount) {
                    if (!heard[j] || fine[j] < BURST_MIN_DB || fine[j] - usual < BURST_ABOVE_USUAL_DB) continue
                    val before = (maxOf(0, j - window) until j).filter { heard[it] }.map { fine[it] }.sorted()
                    if (before.isEmpty()) continue
                    if (fine[j] - before[before.size / 2] >= BURST_JUMP_DB) {
                        val i = j / per
                        if (i in 0 until count) bursts[i] += 1.0
                    }
                }
            }
            return Triple(Timeline(step, loud.toList()), Timeline(step, motion.toList()), Timeline(step, bursts.toList()))
        }

        fun sceneCutsFrom(motion: Timeline): List<Double> =
            motion.values.mapIndexedNotNull { i, v -> if (i > 0 && v >= SCENE_THRESHOLD) i * motion.step else null }
    }
}

/** The parts of analysis, for progress. */
enum class ProcessingPart { Signals, Pictures, Speech }
