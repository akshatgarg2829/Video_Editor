package com.clipforge.server.engine.vision

/** One video frame as RGB bytes (3 per pixel, row by row). */
class Frame(val width: Int, val height: Int, val rgb: ByteArray) {
    init {
        require(rgb.size == width * height * 3) { "expected ${width * height * 3} bytes, got ${rgb.size}" }
    }

    /** Brightness of each pixel, 0–255 (the usual luma weights). */
    fun luma(): IntArray = IntArray(width * height) { i ->
        val r = rgb[i * 3].toInt() and 0xFF
        val g = rgb[i * 3 + 1].toInt() and 0xFF
        val b = rgb[i * 3 + 2].toInt() and 0xFF
        (r * 299 + g * 587 + b * 114) / 1000
    }

    /** The same picture turned a quarter turn clockwise ([clockwise]) or anticlockwise. */
    fun rotated(clockwise: Boolean): Frame {
        val out = ByteArray(rgb.size)
        val w2 = height
        for (y in 0 until height) for (x in 0 until width) {
            val nx = if (clockwise) height - 1 - y else y
            val ny = if (clockwise) x else width - 1 - x
            val from = (y * width + x) * 3
            val to = (ny * w2 + nx) * 3
            out[to] = rgb[from]; out[to + 1] = rgb[from + 1]; out[to + 2] = rgb[from + 2]
        }
        return Frame(w2, width, out)
    }
}

/** Brightness and sharpness of a frame, measured in plain Kotlin (no extra libraries). */
object FrameStats {
    /**
     * How much the top-right corner changed since [previous], beyond what changed in the middle.
     * Shooters show the kill feed there ("You ▸ Enemy"): a new entry appears while the rest of
     * the picture barely changes. When the whole picture moves (turning the camera), both change
     * and this stays near 0. Returns the share of corner pixels that changed, 0 … 1.
     */
    fun cornerChange(previous: Frame?, frame: Frame): Double {
        if (previous == null || previous.width != frame.width || previous.height != frame.height) return 0.0
        val a = previous.luma(); val b = frame.luma()
        val w = frame.width; val h = frame.height
        fun changed(x0: Int, x1: Int, y0: Int, y1: Int): Double {
            var n = 0; var c = 0
            for (y in y0 until y1 step 2) for (x in x0 until x1 step 2) {
                n++
                if (kotlin.math.abs(a[y * w + x] - b[y * w + x]) > 40) c++
            }
            return if (n == 0) 0.0 else c.toDouble() / n
        }
        val corner = changed((w * 0.62).toInt(), w, 0, (h * 0.3).toInt())
        val middle = changed((w * 0.25).toInt(), (w * 0.75).toInt(), (h * 0.35).toInt(), (h * 0.85).toInt())
        return (corner - middle).coerceAtLeast(0.0)
    }

    /** Average brightness, 0 … 1. */
    fun brightness(frame: Frame): Double = frame.luma().average() / 255.0

    /**
     * Sharpness: how strongly neighbouring pixels differ (the variance of the Laplacian, the usual
     * blur measure). Blurry or dark frames score low. Measured on a copy at most 320 px wide, so
     * the number doesn't depend on the video's resolution.
     */
    fun sharpness(frame: Frame): Double {
        val scale = maxOf(1, (frame.width + 319) / 320)
        val w = frame.width / scale
        val h = frame.height / scale
        if (w < 3 || h < 3) return 0.0
        val full = frame.luma()
        val small = IntArray(w * h) { i ->
            val x = (i % w) * scale
            val y = (i / w) * scale
            full[y * frame.width + x]
        }
        var sum = 0.0
        var sumSq = 0.0
        var n = 0
        for (y in 1 until h - 1) for (x in 1 until w - 1) {
            val i = y * w + x
            val lap = (small[i - 1] + small[i + 1] + small[i - w] + small[i + w] - 4 * small[i]).toDouble()
            sum += lap; sumSq += lap * lap; n++
        }
        val mean = sum / n
        return sumSq / n - mean * mean
    }
}
