package com.clipforge.server.engine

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
        val features = FfmpegFeatures.of(ffmpeg)
        val burnCaptions = plan.captions.isNotEmpty() && plan.captionStyle != CaptionStyle.None && features.subtitles
        if (plan.captions.isNotEmpty() && !features.subtitles) {
            log.warn("This FFmpeg can't draw subtitles (no libass): captions are shown in the app only")
        }
        if (burnCaptions) Files.writeString(workDir.resolve("captions.ass"), CaptionBuilder.ass(plan.captions, plan.captionStyle, plan.width, plan.height))
        val music = plan.music?.let { mood ->
            workDir.resolve("music.wav").also { MusicSynth.write(it, plan.outputSeconds + 1, mood) }
        }
        val graph = graph(info, plan, burnCaptions, music != null, features)
        val script = workDir.resolve("filter.txt")
        Files.writeString(script, graph)

        val command = buildList {
            addAll(listOf(ffmpeg, "-hide_banner", "-nostdin", "-nostats", "-y", "-i", input.toAbsolutePath().toString()))
            if (music != null) addAll(listOf("-i", music.toAbsolutePath().toString()))
            // FFmpeg 7+ reads a filter from a file with "-/filter_complex"; older versions use
            // "-filter_complex_script" (removed in FFmpeg 9).
            if (features.major >= 7) addAll(listOf("-/filter_complex", "filter.txt")) else addAll(listOf("-filter_complex_script", "filter.txt"))
            addAll(listOf("-map", "[vout]"))
            if (info.hasAudio || music != null) addAll(listOf("-map", "[aout]", "-c:a", "aac", "-b:a", "160k", "-ar", "48000"))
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

    data class RenderResult(val burnedCaptions: Boolean)

    companion object {
        fun fmt(v: Double): String = String.format(Locale.ROOT, "%.3f", v)

        /** Builds the whole filter graph. Public for tests. */
        fun graph(info: VideoInfo, plan: RenderPlan, burnCaptions: Boolean, music: Boolean, features: FfmpegFeatures): String {
            val parts = mutableListOf<String>()
            // Work at the source's shape, at most 1080 tall, so zooms and joins are cheap.
            val workH = minOf(info.height, if (plan.height > 1080 || plan.width > 1920) 2160 else 1080).let { it / 2 * 2 }
            val workW = (info.width.toDouble() * workH / info.height).toInt() / 2 * 2
            val audio = info.hasAudio
            val inputs = StringBuilder()
            plan.clips.forEachIndexed { i, c ->
                val a = fmt(c.source.start)
                val b = fmt(c.source.end)
                var v = "[0:v]trim=start=$a:end=$b,setpts=PTS-STARTPTS,scale=$workW:$workH,setsar=1"
                if (c.zoom > 1.0) v += ",crop=iw/${fmt(c.zoom)}:ih/${fmt(c.zoom)},scale=$workW:$workH,setsar=1"
                if (c.flash) v += ",fade=t=in:st=0:d=0.18:color=white"
                parts += "$v[v$i]"
                inputs.append("[v$i]")
                if (audio) {
                    val len = c.source.length
                    val fadeOut = fmt((len - 0.03).coerceAtLeast(0.0))
                    parts += "[0:a]atrim=start=$a:end=$b,asetpts=PTS-STARTPTS,aformat=sample_rates=48000:channel_layouts=stereo," +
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
                    if (clean.isNotEmpty()) {
                        parts += "[ac]${clean.joinToString(",")}[acl]"
                        voice = "[acl]"
                    }
                }
                val mixed: String
                if (music) {
                    parts += "[1:a]aformat=sample_rates=48000:channel_layouts=stereo,volume=${fmt(plan.musicGain)}[m]"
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
