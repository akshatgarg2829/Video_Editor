package com.clipforge.server.engine

import com.clipforge.server.video.Segment
import com.clipforge.server.video.VideoProcessingException
import com.clipforge.server.video.runProgram
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/**
 * Step 3 of the engine: turns a [RenderPlan] into the finished MP4 with one FFmpeg run.
 *
 * The filter graph (FFmpeg's recipe for pictures and sound), per kept clip:
 * cut → (zoom in) → (flash) → join all clips → fit to the output shape → colour → frame rate →
 * captions. Sound: cut → tiny fades so cuts don't click → join → (noise cleanup) →
 * (music, pushed down while someone talks) → level to -14 LUFS.
 *
 * The recipe is written to a file in the job's folder and FFmpeg runs *in* that folder, so the
 * captions file can be named without a full path (Windows paths with "C:\" are hard to write
 * inside a filter).
 */
class FfmpegRenderer(private val ffmpeg: String = "ffmpeg") {
    private val log = LoggerFactory.getLogger(FfmpegRenderer::class.java)

    suspend fun render(
        input: Path,
        info: VideoInfo,
        plan: RenderPlan,
        output: Path,
        workDir: Path,
        onProgress: suspend (Double) -> Unit,
    ): RenderResult {
        // Clips played out of time order (a montage ending on its best play, or clips moved by
        // hand) are cut into small files and joined in play order first. Doing it in one FFmpeg
        // run would hold every frame between a clip and the ones played before it in memory,
        // which for 4K footage runs out of RAM.
        if (outOfOrder(plan.clips)) {
            val (joined, joinedInfo, joinedPlan) = reorder(input, info, plan, workDir)
            return renderInOrder(joined, joinedInfo, joinedPlan, output, workDir, onProgress)
        }
        return renderInOrder(input, info, plan, output, workDir, onProgress)
    }

    /** Cuts each clip of [plan] into its own small file and joins them in play order. */
    private suspend fun reorder(input: Path, info: VideoInfo, plan: RenderPlan, workDir: Path): Triple<Path, VideoInfo, RenderPlan> {
        val (workW, workH) = workSize(info, plan)
        val dir = Files.createDirectories(workDir.resolve("play-order"))
        val list = StringBuilder()
        val clips = mutableListOf<PlannedClip>()
        var at = 0.0
        plan.clips.forEachIndexed { i, c ->
            val part = dir.resolve("part_%03d.mkv".format(Locale.ROOT, i))
            var made = 0.0
            val command = buildList {
                addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-y"))
                addAll(listOf("-ss", fmt(c.source.start), "-i", input.toAbsolutePath().toString(), "-t", fmt(c.source.length)))
                addAll(listOf("-map", "0:v:0", "-vf", "scale=$workW:$workH,setsar=1", "-c:v", "libx264", "-preset", "ultrafast", "-crf", "15"))
                if (info.hasAudio) addAll(listOf("-map", "0:a:0", "-c:a", "pcm_s16le", "-ar", "48000", "-ac", "2")) else add("-an")
                addAll(listOf("-progress", "pipe:1", part.toAbsolutePath().toString()))
            }
            runProgram(
                command,
                missingMessage = MediaAnalyzer.MISSING_FFMPEG,
                failedMessage = "Editing failed while rendering the video.",
                directory = workDir,
            ) { line ->
                if (line.startsWith("out_time_us=")) line.substringAfter('=').toLongOrNull()?.takeIf { it > 0 }?.let { made = it / 1_000_000.0 }
            }
            val length = (if (made > 0) minOf(made, c.source.length) else c.source.length) - 0.01
            clips += c.copy(source = Segment(at, at + length.coerceAtLeast(0.05)))
            at += if (made > 0) made else c.source.length
            list.append("file '").append(part.fileName.toString()).append("'\n")
        }
        Files.writeString(dir.resolve("list.txt"), list.toString())
        val joined = workDir.resolve("play-order.mkv")
        runProgram(
            listOf(ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-y", "-f", "concat", "-safe", "0", "-i", "list.txt", "-c", "copy", joined.toAbsolutePath().toString()),
            missingMessage = MediaAnalyzer.MISSING_FFMPEG,
            failedMessage = "Editing failed while rendering the video.",
            directory = dir,
        ) { }
        dir.toFile().listFiles()?.filter { it.name.startsWith("part_") }?.forEach { it.delete() }
        return Triple(joined, info.copy(duration = at, width = workW, height = workH), plan.copy(clips = clips))
    }

    private suspend fun renderInOrder(
        input: Path,
        info: VideoInfo,
        plan: RenderPlan,
        output: Path,
        workDir: Path,
        onProgress: suspend (Double) -> Unit,
    ): RenderResult {
        val features = FfmpegFeatures.of(ffmpeg)
        val burnCaptions = plan.captions.isNotEmpty() && plan.captionStyle != CaptionStyle.None && features.subtitles
        if ((plan.captions.isNotEmpty() || plan.overlays.isNotEmpty()) && !features.subtitles) {
            log.warn("This FFmpeg can't draw subtitles (no libass): captions and text are shown in the app only")
        }
        // Captions and the user's text items share one subtitles file.
        val drawText = features.subtitles && (burnCaptions || plan.overlays.isNotEmpty())
        if (drawText) {
            val chunks = if (burnCaptions) plan.captions else emptyList()
            Files.writeString(workDir.resolve("captions.ass"), CaptionBuilder.ass(chunks, plan.captionStyle, plan.width, plan.height, plan.captionLook, plan.overlays))
        }
        val music = plan.music?.let { mood ->
            workDir.resolve("music.wav").also { MusicSynth.write(it, plan.outputSeconds + 1, mood) }
        }
        val graph = graph(info, plan, drawText, music != null, features)
        val script = workDir.resolve("filter.txt")
        Files.writeString(script, graph)

        val command = buildList {
            addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-y", "-i", input.toAbsolutePath().toString()))
            if (music != null) addAll(listOf("-i", music.toAbsolutePath().toString()))
            // FFmpeg 7+ reads a filter from a file with "-/filter_complex"; older versions use
            // "-filter_complex_script" (removed in FFmpeg 9).
            if (features.major >= 7) addAll(listOf("-/filter_complex", "filter.txt")) else addAll(listOf("-filter_complex_script", "filter.txt"))
            addAll(listOf("-map", "[vout]"))
            if ((info.hasAudio && !plan.muteSource) || music != null) addAll(listOf("-map", "[aout]", "-c:a", "aac", "-b:a", "160k", "-ar", "48000"))
            addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "21"))
            addAll(listOf("-movflags", "+faststart", "-progress", "pipe:1", output.toAbsolutePath().toString()))
        }
        val total = plan.outputSeconds.coerceAtLeast(0.1)
        runProgram(
            command,
            missingMessage = MediaAnalyzer.MISSING_FFMPEG,
            failedMessage = "Editing failed while rendering the video.",
            directory = workDir,
        ) { line ->
            if (line.startsWith("out_time_us=")) {
                line.substringAfter('=').toLongOrNull()?.takeIf { it >= 0 }?.let { onProgress(it / 1_000_000.0 / total) }
            }
        }
        return RenderResult(burnedCaptions = burnCaptions)
    }

    /** One frame of [video] at [atSeconds], 480 px wide, as a JPEG. */
    suspend fun thumbnail(video: Path, atSeconds: Double, output: Path) {
        runProgram(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-y", "-ss", fmt(atSeconds.coerceAtLeast(0.0)), "-i", video.toString(),
                "-frames:v", "1", "-vf", "scale=480:-2", "-q:v", "4", output.toString(),
            ),
            missingMessage = MediaAnalyzer.MISSING_FFMPEG,
            failedMessage = "Couldn't make a thumbnail.",
        )
        if (!Files.exists(output)) throw VideoProcessingException("Couldn't make a thumbnail.")
    }

    /**
     * Joins clips one after another into [output]: every clip is fitted (with black bars if its
     * shape differs) to the first clip's size, at 30 fps, with stereo sound (silence for clips
     * without any).
     */
    suspend fun join(inputs: List<Path>, infos: List<VideoInfo>, output: Path) {
        val first = infos.first()
        val scale = minOf(1.0, 1920.0 / maxOf(first.width, first.height))
        val w = (first.width * scale).toInt() / 2 * 2
        val h = (first.height * scale).toInt() / 2 * 2
        val parts = mutableListOf<String>()
        val concat = StringBuilder()
        infos.forEachIndexed { i, info ->
            parts += "[$i:v]scale=$w:$h:force_original_aspect_ratio=decrease,pad=$w:$h:(ow-iw)/2:(oh-ih)/2,setsar=1,fps=30,format=yuv420p[v$i]"
            parts += if (info.hasAudio) {
                "[$i:a]aformat=sample_rates=48000:channel_layouts=stereo,asetpts=PTS-STARTPTS[a$i]"
            } else {
                "anullsrc=r=48000:cl=stereo,atrim=duration=${fmt(info.duration)}[a$i]"
            }
            concat.append("[v$i][a$i]")
        }
        parts += "${concat}concat=n=${infos.size}:v=1:a=1[vout][aout]"
        val command = buildList {
            addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-y"))
            inputs.forEach { addAll(listOf("-i", it.toAbsolutePath().toString())) }
            addAll(listOf("-filter_complex", parts.joinToString(";"), "-map", "[vout]", "-map", "[aout]"))
            // "-f mp4": the worker's file is called just "input", so FFmpeg can't guess the format from its name.
            addAll(listOf("-c:v", "libx264", "-preset", "veryfast", "-crf", "18", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", "-f", "mp4", output.toAbsolutePath().toString()))
        }
        runProgram(command, missingMessage = MediaAnalyzer.MISSING_FFMPEG, failedMessage = "Couldn't join the clips. Is each one a video?")
    }

    /** [frames] small pictures evenly across the video, side by side in one JPEG (160 px each). */
    suspend fun filmstrip(video: Path, durationSeconds: Double, frames: Int, output: Path): Boolean {
        val rate = frames / durationSeconds.coerceAtLeast(1.0)
        val filter = "fps=${fmt(rate)},scale=160:90:force_original_aspect_ratio=increase,crop=160:90,tile=${frames}x1"
        // Key frames only: much faster on long videos, and plenty for little pictures.
        for (fast in listOf(true, false)) {
            val command = buildList {
                addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-y"))
                if (fast) addAll(listOf("-skip_frame", "nokey"))
                addAll(listOf("-i", video.toString(), "-an", "-vf", filter, "-frames:v", "1", "-q:v", "5", output.toString()))
            }
            val ok = runCatching { runProgram(command, MediaAnalyzer.MISSING_FFMPEG, "Couldn't make the filmstrip.") }.isSuccess
            if (ok && Files.exists(output) && Files.size(output) > 0) return true
        }
        return false
    }

    /**
     * A cover picture (YouTube thumbnail or Short cover): the frame at [atSeconds], filled to
     * [width]×[height], with [text] in big letters in one of three looks.
     */
    suspend fun cover(video: Path, atSeconds: Double, text: String, look: String, width: Int, height: Int, workDir: Path, output: Path) {
        val features = FfmpegFeatures.of(ffmpeg)
        val withText = text.isNotBlank() && features.subtitles
        if (withText) Files.writeString(workDir.resolve("cover.ass"), CaptionBuilder.coverAss(text, look, width, height))
        val pop = when (look) {
            "clean" -> "eq=contrast=1.04:saturation=1.05"
            else -> "eq=contrast=1.15:saturation=1.35:brightness=0.02,unsharp=5:5:0.6"
        }
        val vf = "scale=$width:$height:force_original_aspect_ratio=increase,crop=$width:$height,setsar=1,$pop" + if (withText) ",subtitles=cover.ass" else ""
        runProgram(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-y", "-ss", fmt(atSeconds.coerceAtLeast(0.0)), "-i", video.toAbsolutePath().toString(),
                "-frames:v", "1", "-vf", vf, "-q:v", "3", output.toAbsolutePath().toString(),
            ),
            missingMessage = MediaAnalyzer.MISSING_FFMPEG,
            failedMessage = "Couldn't make the cover picture.",
            directory = workDir,
        )
        if (!Files.exists(output)) throw VideoProcessingException("Couldn't make the cover picture.")
    }

    /** [video]'s sound from [start] to [end] seconds, 16 kHz mono 16-bit WAV. */
    suspend fun audioClip(video: Path, start: Double, end: Double, output: Path) {
        runProgram(
            listOf(
                ffmpeg, "-hide_banner", "-nostdin", "-y", "-ss", fmt(start), "-to", fmt(end), "-i", video.toAbsolutePath().toString(),
                "-vn", "-ac", "1", "-ar", "16000", "-c:a", "pcm_s16le", "-f", "wav", output.toAbsolutePath().toString(),
            ),
            missingMessage = MediaAnalyzer.MISSING_FFMPEG,
            failedMessage = "Couldn't cut the audio.",
        )
    }

    data class RenderResult(val burnedCaptions: Boolean)

    companion object {
        fun fmt(v: Double): String = String.format(Locale.ROOT, "%.3f", v)

        /** True when some clip plays before one that comes earlier in the source. */
        fun outOfOrder(clips: List<PlannedClip>): Boolean =
            clips.zipWithNext().any { (a, b) -> b.source.start < a.source.start }

        /** The size pictures are worked on: the source's shape, at most 1080 tall (2160 for 4K output). */
        fun workSize(info: VideoInfo, plan: RenderPlan): Pair<Int, Int> {
            val workH = minOf(info.height, if (plan.height > 1080 || plan.width > 1920) 2160 else 1080).let { it / 2 * 2 }
            val workW = (info.width.toDouble() * workH / info.height).toInt() / 2 * 2
            return workW to workH
        }

        /** Builds the whole filter graph. Public for tests. */
        fun graph(info: VideoInfo, plan: RenderPlan, burnCaptions: Boolean, music: Boolean, features: FfmpegFeatures): String {
            val parts = mutableListOf<String>()
            // Work at the source's shape, at most 1080 tall, so zooms and joins are cheap.
            val (workW, workH) = workSize(info, plan)
            // "Mute it": the video's own sound is left out entirely (music, if on, is still added).
            val audio = info.hasAudio && !plan.muteSource
            val inputs = StringBuilder()
            plan.clips.forEachIndexed { i, c ->
                val a = fmt(c.source.start)
                val b = fmt(c.source.end)
                val pts = if (c.speed == 1.0) "PTS-STARTPTS" else "(PTS-STARTPTS)/${fmt(c.speed)}"
                var v = "[0:v]trim=start=$a:end=$b,setpts=$pts,scale=$workW:$workH,setsar=1"
                if (c.zoom > 1.0) v += ",crop=iw/${fmt(c.zoom)}:ih/${fmt(c.zoom)},scale=$workW:$workH,setsar=1"
                if (c.flash) v += ",fade=t=in:st=0:d=0.18:color=white"
                parts += "$v[v$i]"
                inputs.append("[v$i]")
                if (audio) {
                    val len = c.outputLength
                    val fadeOut = fmt((len - 0.03).coerceAtLeast(0.0))
                    val tempo = if (c.speed == 1.0) "" else atempo(c.speed).joinToString("") { "atempo=${fmt(it)}," }
                    parts += "[0:a]atrim=start=$a:end=$b,asetpts=PTS-STARTPTS,$tempo" + "aformat=sample_rates=48000:channel_layouts=stereo," +
                        "afade=t=in:st=0:d=0.02,afade=t=out:st=$fadeOut:d=0.03[a$i]"
                    inputs.append("[a$i]")
                }
            }
            parts += "${inputs}concat=n=${plan.clips.size}:v=1:a=${if (audio) 1 else 0}[vc]${if (audio) "[ac]" else ""}"

            // Fit to the output shape.
            val w = plan.width
            val h = plan.height
            val video = StringBuilder()
            when (plan.reframe) {
                Reframe.Fill -> video.append("[vc]scale=$w:$h:force_original_aspect_ratio=increase,crop=$w:$h,setsar=1")
                Reframe.FitBlur -> {
                    parts += "[vc]split=2[bgsrc][fgsrc]"
                    parts += "[bgsrc]scale=$w:$h:force_original_aspect_ratio=increase,crop=$w:$h,boxblur=20:2,eq=brightness=-0.12[bg]"
                    parts += "[fgsrc]scale=$w:$h:force_original_aspect_ratio=decrease,setsar=1[fg]"
                    video.append("[bg][fg]overlay=(W-w)/2:(H-h)/2,setsar=1")
                }
            }
            plan.color?.let { video.append(",").append(colorFilter(it)) }
            video.append(",fps=${plan.fps}")
            if (burnCaptions) video.append(",subtitles=captions.ass")
            video.append(",format=yuv420p[vout]")
            parts += video.toString()

            // Sound.
            if (audio || music) {
                var voice = if (audio) "[ac]" else null
                if (audio) {
                    val clean = mutableListOf<String>()
                    if (plan.denoise) {
                        clean += "highpass=f=70"
                        if (features.afftdn) clean += "afftdn=nf=-25"
                    }
                    if (plan.sourceGain != 1.0) clean += "volume=${fmt(plan.sourceGain)}"
                    if (clean.isNotEmpty()) {
                        parts += "[ac]${clean.joinToString(",")}[acl]"
                        voice = "[acl]"
                    }
                }
                val mixed: String
                if (music) {
                    val delay = (plan.musicStart.coerceAtLeast(0.0) * 1000).toLong()
                    val wait = if (delay > 0) "adelay=$delay|$delay," else ""
                    parts += "[1:a]${wait}aformat=sample_rates=48000:channel_layouts=stereo,volume=${fmt(plan.musicGain)}[m]"
                    if (voice != null) {
                        if (features.sidechain) {
                            parts += "${voice}asplit=2[vo][sc]"
                            parts += "[m][sc]sidechaincompress=threshold=${fmt(plan.duckThreshold)}:ratio=8:attack=20:release=400[md]"
                            parts += "[vo][md]amix=inputs=2:duration=first:normalize=0[mix]"
                        } else {
                            parts += "$voice[m]amix=inputs=2:duration=first:normalize=0[mix]"
                        }
                        mixed = "[mix]"
                    } else {
                        parts += "[m]atrim=end=${fmt(plan.outputSeconds)}[mix]"
                        mixed = "[mix]"
                    }
                } else {
                    mixed = voice!!
                }
                val level = if (plan.levelLoudness && features.loudnorm) "loudnorm=I=-14:TP=-1.5:LRA=11," else ""
                parts += "${mixed}${level}aresample=48000[aout]"
            }
            return parts.joinToString(";\n")
        }

        /** FFmpeg's atempo works between 0.5× and 2×, so bigger changes are a chain: 4× = 2 × 2. */
        fun atempo(speed: Double): List<Double> {
            val steps = mutableListOf<Double>()
            var left = speed
            while (left > 2.0) { steps += 2.0; left /= 2.0 }
            while (left < 0.5) { steps += 0.5; left /= 0.5 }
            steps += left
            return steps
        }

        fun colorFilter(look: ColorLook): String = when (look) {
            ColorLook.Natural -> "eq=contrast=1.04:saturation=1.06"
            ColorLook.Vivid -> "eq=contrast=1.08:saturation=1.3:brightness=0.01,unsharp=5:5:0.4"
            ColorLook.Warm -> "colorbalance=rs=0.05:gs=0.01:bs=-0.05:rm=0.03:bm=-0.03,eq=saturation=1.1:contrast=1.04"
            ColorLook.Cinematic -> "colorbalance=rs=-0.05:bs=0.08:rh=0.08:bh=-0.06,eq=contrast=1.1:saturation=0.9"
            ColorLook.Mono -> "hue=s=0,eq=contrast=1.1"
        }
    }
}

/**
 * What the installed FFmpeg can do: its version (which decides how to pass a filter file) and
 * whether optional filters are built in (captions need libass; some minimal builds lack it).
 * Checked once per FFmpeg program.
 */
data class FfmpegFeatures(
    val major: Int,
    val subtitles: Boolean,
    val afftdn: Boolean,
    val sidechain: Boolean,
    val loudnorm: Boolean,
) {
    companion object {
        private val cache = mutableMapOf<String, FfmpegFeatures>()
        private val lock = Mutex()

        suspend fun of(ffmpeg: String): FfmpegFeatures = lock.withLock {
            cache[ffmpeg] ?: detect(ffmpeg).also { cache[ffmpeg] = it }
        }

        private suspend fun detect(ffmpeg: String): FfmpegFeatures {
            val version = StringBuilder()
            runProgram(listOf(ffmpeg, "-hide_banner", "-version"), MediaAnalyzer.MISSING_FFMPEG, "Couldn't run FFmpeg.") { version.appendLine(it) }
            val filters = StringBuilder()
            runProgram(listOf(ffmpeg, "-hide_banner", "-filters"), MediaAnalyzer.MISSING_FFMPEG, "Couldn't run FFmpeg.") { filters.appendLine(it) }
            val list = filters.toString()
            fun has(name: String) = Regex("\\s$name\\s").containsMatchIn(list)
            return FfmpegFeatures(
                major = majorVersion(version.toString()),
                subtitles = has("subtitles"),
                afftdn = has("afftdn"),
                sidechain = has("sidechaincompress"),
                loudnorm = has("loudnorm"),
            )
        }

        /**
         * "ffmpeg version 6.1.1-3ubuntu5" → 6; "ffmpeg version 9.1-essentials_build" → 9.
         * Builds from the development branch ("N-12345-g…", "2025-12-01-git-…") are newer than any release.
         */
        fun majorVersion(text: String): Int {
            val v = Regex("ffmpeg version (\\S+)").find(text)?.groupValues?.get(1) ?: return 99
            val n = Regex("^n?(\\d+)").find(v)?.groupValues?.get(1)?.toIntOrNull() ?: return 99
            return if (n >= 1000) 99 else n
        }
    }
}
