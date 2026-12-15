package com.clipforge.server.video

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.slf4j.LoggerFactory
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.coroutines.cancellation.CancellationException

/**
 * Edits videos with **FFmpeg**, the free command-line tool almost every video app uses inside.
 * The server runs it as a separate program, the same way you would in a terminal:
 *
 * 1. **Analysing:** `ffprobe` reads the video's length and whether it has sound.
 * 2. **Finding silences:** `ffmpeg -af silencedetect` listens for quiet stretches.
 * 3. **Cutting:** [EditPlan] decides which parts to keep (and trims to the target length).
 * 4. **Rendering:** `ffmpeg` cuts, joins and reframes in one pass and writes an MP4 (H.264 + AAC).
 *
 * Progress comes from `-progress pipe:1`: FFmpeg prints `out_time_us=...` lines as it works.
 */
class FfmpegVideoProcessor(
    private val ffmpeg: String = "ffmpeg",
    private val ffprobe: String = "ffprobe",
) : VideoProcessor {

    private val log = LoggerFactory.getLogger(FfmpegVideoProcessor::class.java)

    override suspend fun process(
        input: Path,
        output: Path,
        request: EditRequest,
        onProgress: suspend (ProcessingStep, Double) -> Unit,
    ): ProcessedVideo {
        onProgress(ProcessingStep.Analysing, 0.0)
        val info = probe(input)
        log.info("Input: {} s, audio: {}", info.duration, info.hasAudio)
        onProgress(ProcessingStep.Analysing, 1.0)

        val silences = if (request.removeSilences && info.hasAudio) {
            findSilences(input, info.duration) { onProgress(ProcessingStep.FindingSilences, it) }
        } else {
            emptyList()
        }
        onProgress(ProcessingStep.FindingSilences, 1.0)

        onProgress(ProcessingStep.Cutting, 0.0)
        val kept = EditPlan.keepSegments(info.duration, silences)
            .let { EditPlan.limitCount(it) }
            .let { EditPlan.limitLength(it, request.targetSeconds) }
        val keptSeconds = kept.sumOf { it.length }
        log.info("Keeping {} segment(s), {} s of {} s", kept.size, keptSeconds, info.duration)
        onProgress(ProcessingStep.Cutting, 1.0)

        val (width, height) = EditPlan.outputSize(request.aspectRatio)
        val script = Files.createTempFile(output.parent, "filter", ".txt")
        try {
            Files.writeString(script, EditPlan.filterGraph(kept, info.hasAudio, width, height))
            val command = buildList {
                addAll(listOf(ffmpeg, "-hide_banner", "-nostats", "-y", "-i", input.toString()))
                addAll(listOf("-filter_complex_script", script.toString(), "-map", "[vout]"))
                if (info.hasAudio) addAll(listOf("-map", "[aout]", "-c:a", "aac", "-b:a", "128k"))
                addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p"))
                // "faststart" puts the index at the front, so phones can start playing before the end arrives.
                addAll(listOf("-movflags", "+faststart", "-progress", "pipe:1", output.toString()))
            }
            onProgress(ProcessingStep.Rendering, 0.0)
            run(command) { line ->
                outTimeSeconds(line)?.let { onProgress(ProcessingStep.Rendering, it / keptSeconds) }
            }
        } finally {
            Files.deleteIfExists(script)
        }
        onProgress(ProcessingStep.Rendering, 1.0)

        val result = probe(output)
        return ProcessedVideo(durationSeconds = result.duration.toInt(), sizeBytes = Files.size(output))
    }

    private data class ProbeInfo(val duration: Double, val hasAudio: Boolean)

    /** `ffprobe` answers in JSON: the format's duration and one entry per stream (video, audio...). */
    override suspend fun thumbnail(input: Path, output: Path) {
        // "thumbnail" looks at the first 60 frames and keeps the most typical one, which skips
        // black or blurry first frames. scale=480:-2 makes it 480 px wide, keeping the shape.
        run(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-y", "-i", input.toString(),
                "-vf", "thumbnail=60,scale=480:-2", "-frames:v", "1", "-q:v", "4", output.toString(),
            ),
        ) { }
    }

    private suspend fun probe(file: Path): ProbeInfo {
        val output = StringBuilder()
        run(listOf(ffprobe, "-v", "error", "-show_entries", "format=duration:stream=codec_type", "-of", "json", file.toString())) {
            output.appendLine(it)
        }
        val json = try {
            Json.parseToJsonElement(output.toString()).jsonObject
        } catch (e: Exception) {
            throw VideoProcessingException("This file doesn't look like a video we can read.", e)
        }
        val duration = json["format"]?.jsonObject?.get("duration")?.jsonPrimitive?.doubleOrNull
            ?: throw VideoProcessingException("Couldn't tell how long this video is.")
        val streams = json["streams"]?.jsonArray.orEmpty().map { it.jsonObject["codec_type"]?.jsonPrimitive?.contentOrNull }
        if ("video" !in streams) throw VideoProcessingException("This file has no video in it.")
        return ProbeInfo(duration, hasAudio = "audio" in streams)
    }

    private suspend fun findSilences(input: Path, duration: Double, onProgress: suspend (Double) -> Unit): List<Segment> {
        val output = StringBuilder()
        val filter = "silencedetect=noise=${EditPlan.SILENCE_THRESHOLD_DB}dB:d=${EditPlan.MIN_SILENCE_SECONDS}"
        run(listOf(ffmpeg, "-hide_banner", "-nostats", "-i", input.toString(), "-vn", "-af", filter, "-f", "null", "-progress", "pipe:1", "-")) { line ->
            output.appendLine(line)
            outTimeSeconds(line)?.let { onProgress(it / duration) }
        }
        return EditPlan.parseSilences(output.toString(), duration)
    }

    /** `out_time_us=12345678` → 12.3 seconds. */
    private fun outTimeSeconds(line: String): Double? =
        line.takeIf { it.startsWith("out_time_us=") }?.substringAfter('=')?.toLongOrNull()?.takeIf { it >= 0 }?.let { it / 1_000_000.0 }

    /**
     * Runs a program and hands each line it prints to [onLine] (its normal and error output
     * together). Fails with the last lines of output if it exits with an error. If the coroutine
     * is cancelled (server stopping), the program is stopped too.
     */
    private suspend fun run(command: List<String>, onLine: suspend (String) -> Unit) = withContext(Dispatchers.IO) {
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (e: IOException) {
            throw VideoProcessingException("The video tools (FFmpeg) aren't installed on the server.", e)
        }
        LiveProcesses.add(process)
        val tail = ArrayDeque<String>()
        try {
            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    ensureActive() // stop reading if the job was cancelled
                    onLine(line)
                    tail.addLast(line)
                    if (tail.size > 15) tail.removeFirst()
                }
            }
            val exit = runInterruptible { process.waitFor() }
            if (exit != 0) {
                log.warn("{} failed ({}):\n{}", command.first(), exit, tail.joinToString("\n"))
                throw VideoProcessingException("Editing failed while processing the video.")
            }
        } catch (e: CancellationException) {
            process.destroyForcibly()
            throw e
        } finally {
            if (process.isAlive) process.destroyForcibly()
            LiveProcesses.remove(process)
        }
    }
}

/**
 * The FFmpeg processes running right now. If the server is stopped mid-edit
 * (Ctrl+C, or the operating system asks it to stop), a JVM shutdown hook kills
 * them, so no FFmpeg keeps running on its own. The job itself is picked up
 * again on the next start (see JobWorker.start).
 */
private object LiveProcesses {
    private val processes = java.util.concurrent.ConcurrentHashMap.newKeySet<Process>()

    init {
        Runtime.getRuntime().addShutdownHook(Thread { processes.forEach { it.destroyForcibly() } })
    }

    fun add(process: Process) { processes.add(process) }
    fun remove(process: Process) { processes.remove(process) }
}
