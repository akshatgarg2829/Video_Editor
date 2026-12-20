package com.clipforge.server.engine

import com.clipforge.server.engine.vision.Detection
import com.clipforge.server.engine.vision.Frame
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.serialization.Serializable
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.time.Clock
import java.time.Instant
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/** A thing in the live picture, in 0–1 coordinates of that picture. */
@Serializable
data class LiveBox(val label: String, val confidence: Double, val x1: Double, val y1: Double, val x2: Double, val y2: Double)

/** A stretch of the footage: kept, cut, a bad shot, or one of several Shorts ([label] says which). */
@Serializable
data class LiveSpan(val start: Double, val end: Double, val label: String = "")

/** `GET /api/v1/jobs/{id}/live`: what the server is doing with this edit right now. */
@Serializable
data class LiveDto(
    val jobId: String,
    /** "analysing", "transcribing", "planning", "rendering", "saving", "done", "failed"… */
    val step: String,
    /** 0–100, the same as the job's progress. */
    val progress: Int,
    /** The footage's length in seconds (0 until it's known). */
    val footageSeconds: Double = 0.0,
    /** Where in the footage the latest picture is from, and its version (changes with every new picture). */
    val frameAt: Double? = null,
    val frameVersion: Int = 0,
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    /** What the detector found in that picture. */
    val boxes: List<LiveBox> = emptyList(),
    val sideways: Boolean = false,
    val brightness: Double? = null,
    /** Pictures looked at so far, and what's been seen in them (seconds on screen). */
    val piecesLooked: Int = 0,
    val seen: List<SeenLabel> = emptyList(),
    val badShots: List<LiveSpan> = emptyList(),
    /** The footage's kind and the description as understood, once known. */
    val kind: String? = null,
    val understood: String? = null,
    /** The plan, once made: kept and cut stretches, or the Shorts picked. */
    val kept: List<LiveSpan> = emptyList(),
    val cut: List<LiveSpan> = emptyList(),
    val shorts: List<LiveSpan> = emptyList(),
    /** "Rendering Short 3 of 10" while rendering. */
    val rendering: String? = null,
    /** The latest things the server did, oldest first. */
    val log: List<String> = emptyList(),
    val finished: Boolean = false,
    val error: String? = null,
)

/**
 * What one running edit is doing, kept in memory so the app (and a browser page) can watch it.
 * The engine and the worker write to it as they go; readers get a [snapshot] and the latest
 * picture as a small JPEG. Cheap: only the latest picture is kept, at most about 3 a second.
 */
class LiveState(val jobId: String, val userId: String, private val clock: Clock = Clock.systemUTC()) {
    private var step = "queued"
    private var progress = 0
    private var footage = 0.0
    private var frameAt: Double? = null
    private var frameVersion = 0
    private var frameSize = 0 to 0
    private var jpeg: ByteArray? = null
    private var boxes = emptyList<LiveBox>()
    private var sideways = false
    private var brightness: Double? = null
    private var pieces = 0
    private val seen = LinkedHashMap<String, Double>()
    private var badShots = emptyList<LiveSpan>()
    private var kind: String? = null
    private var understood: String? = null
    private var kept = emptyList<LiveSpan>()
    private var cut = emptyList<LiveSpan>()
    private var shorts = emptyList<LiveSpan>()
    private var rendering: String? = null
    private val log = ArrayDeque<String>()
    private var lastFrameMillis = 0L
    @Volatile var finishedAt: Instant? = null
        private set
    private var error: String? = null

    @Synchronized fun step(name: String, percent: Int) {
        step = name
        progress = percent.coerceIn(0, 100)
    }

    @Synchronized fun log(line: String) {
        log.addLast(line)
        while (log.size > MAX_LOG) log.removeFirst()
    }

    @Synchronized fun footage(seconds: Double) {
        footage = seconds
    }

    /** True when a new picture is worth sending (at most about 3 a second). */
    @Synchronized fun wantsFrame(): Boolean = clock.millis() - lastFrameMillis >= FRAME_EVERY_MILLIS

    /**
     * One picture looked at, [pieceSeconds] of footage long. The picture (the right way up) is
     * shrunk and kept as a JPEG only when [wantsFrame]; what's in it always counts.
     */
    fun frame(at: Double, pieceSeconds: Double, picture: Frame?, found: List<Detection>, turned: Boolean, light: Double) {
        val encoded = if (picture != null && wantsFrame()) encodeJpeg(picture) else null
        synchronized(this) {
            pieces++
            found.map { it.label }.distinct().forEach { seen[it] = (seen[it] ?: 0.0) + pieceSeconds }
            if (encoded != null) {
                lastFrameMillis = clock.millis()
                jpeg = encoded.first
                frameSize = encoded.second
                frameAt = at
                frameVersion++
                boxes = found.map { LiveBox(it.label, round2(it.confidence), round3(it.x1), round3(it.y1), round3(it.x2), round3(it.y2)) }
                sideways = turned
                brightness = round2(light)
            }
        }
    }

    /** What's in the footage, all at once (an analysis saved from an earlier edit). */
    @Synchronized fun seen(labels: List<Pair<String, Double>>, pieces: Int) {
        seen.clear()
        labels.forEach { (label, seconds) -> seen[label] = seconds }
        this.pieces = pieces
    }

    @Synchronized fun badShots(spans: List<LiveSpan>) {
        badShots = spans
    }

    @Synchronized fun understood(kind: String?, understood: String?) {
        this.kind = kind
        this.understood = understood
    }

    @Synchronized fun plan(kept: List<LiveSpan>, cut: List<LiveSpan>, shorts: List<LiveSpan> = emptyList()) {
        this.kept = kept
        this.cut = cut
        this.shorts = shorts
    }

    @Synchronized fun rendering(text: String?) {
        rendering = text
    }

    @Synchronized fun finish(error: String?) {
        this.error = error
        step = if (error == null) "done" else "failed"
        if (error == null) progress = 100
        rendering = null
        finishedAt = clock.instant()
    }

    @Synchronized fun frameJpeg(): ByteArray? = jpeg

    @Synchronized fun snapshot() = LiveDto(
        jobId = jobId, step = step, progress = progress, footageSeconds = footage,
        frameAt = frameAt, frameVersion = frameVersion, frameWidth = frameSize.first, frameHeight = frameSize.second,
        boxes = boxes, sideways = sideways, brightness = brightness,
        piecesLooked = pieces,
        // Seen for at least a second (a single picture's mistake doesn't show), most first.
        seen = seen.entries.filter { it.value >= 1.0 }.sortedByDescending { it.value }.take(12).map { SeenLabel(it.key, (it.value * 10).toInt() / 10.0) },
        badShots = badShots, kind = kind, understood = understood,
        kept = kept, cut = cut, shorts = shorts, rendering = rendering,
        log = log.toList(), finished = finishedAt != null, error = error,
    )

    private fun round2(v: Double) = Math.round(v * 100) / 100.0
    private fun round3(v: Double) = Math.round(v * 1000) / 1000.0

    companion object {
        const val MAX_LOG = 14
        const val FRAME_EVERY_MILLIS = 300L
        private const val MAX_SIDE = 480

        /** The picture at most 480 px on its long side, as a JPEG; with its size. */
        fun encodeJpeg(frame: Frame): Pair<ByteArray, Pair<Int, Int>> {
            val full = BufferedImage(frame.width, frame.height, BufferedImage.TYPE_INT_RGB)
            val px = IntArray(frame.width * frame.height) { i ->
                ((frame.rgb[i * 3].toInt() and 0xFF) shl 16) or ((frame.rgb[i * 3 + 1].toInt() and 0xFF) shl 8) or (frame.rgb[i * 3 + 2].toInt() and 0xFF)
            }
            full.setRGB(0, 0, frame.width, frame.height, px, 0, frame.width)
            val scale = minOf(1.0, MAX_SIDE.toDouble() / maxOf(frame.width, frame.height))
            val w = maxOf(1, (frame.width * scale).toInt())
            val h = maxOf(1, (frame.height * scale).toInt())
            val small = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
            small.createGraphics().apply {
                setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
                drawImage(full, 0, 0, w, h, null)
                dispose()
            }
            val out = ByteArrayOutputStream()
            javax.imageio.ImageIO.write(small, "jpg", out)
            return out.toByteArray() to (w to h)
        }
    }
}

/** Carries a job's [LiveState] down to the engine, so analysis and rendering can report to it. */
class LiveSink(val state: LiveState) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<LiveSink>
}

/** The running job's live state, if someone may be watching (null in tests and tools). */
suspend fun liveState(): LiveState? = currentCoroutineContext()[LiveSink]?.state

/**
 * Every running and recently finished edit's live state. Finished ones stay 15 minutes, so the
 * app can still show the end. Also signs links for the browser page (`/live/{jobId}?t=…`), which
 * can't send the app's login.
 */
class LiveBoard(private val secret: String, private val clock: Clock = Clock.systemUTC()) {
    private val states = ConcurrentHashMap<String, LiveState>()

    fun start(jobId: String, userId: String): LiveState {
        cleanUp()
        return LiveState(jobId, userId, clock).also { states[jobId] = it }
    }

    /** The live state of [jobId], only for its owner. */
    fun get(userId: String, jobId: String): LiveState? = states[jobId]?.takeIf { it.userId == userId }

    /** A link to watch [jobId] in a browser for [seconds] (path and query; the host is the server's). */
    fun link(userId: String, jobId: String, seconds: Long = LINK_SECONDS): Pair<String, Instant>? {
        if (get(userId, jobId) == null) return null
        val expires = clock.instant().plusSeconds(seconds)
        return "/live/$jobId?t=${sign(jobId, userId, expires.epochSecond)}.${expires.epochSecond}" to expires
    }

    /** The live state a browser link opens, if its token is right and still valid. */
    fun forToken(jobId: String, token: String?): LiveState? {
        val state = states[jobId] ?: return null
        val sig = token?.substringBeforeLast('.') ?: return null
        val expires = token.substringAfterLast('.').toLongOrNull() ?: return null
        if (expires < clock.instant().epochSecond) return null
        val expected = sign(jobId, state.userId, expires)
        return state.takeIf { java.security.MessageDigest.isEqual(expected.toByteArray(), sig.toByteArray()) }
    }

    private fun sign(jobId: String, userId: String, expires: Long): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret.toByteArray(), "HmacSHA256")) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal("live:$jobId:$userId:$expires".toByteArray()))
    }

    private fun cleanUp() {
        val cutoff = clock.instant().minusSeconds(KEEP_FINISHED_SECONDS)
        states.entries.removeIf { (_, s) -> s.finishedAt?.isBefore(cutoff) == true }
    }

    companion object {
        const val KEEP_FINISHED_SECONDS = 15 * 60L
        const val LINK_SECONDS = 2 * 3600L
    }
}
