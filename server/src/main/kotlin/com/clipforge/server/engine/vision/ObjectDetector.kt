package com.clipforge.server.engine.vision

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.file.Path
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** A thing found in a frame: its name, how sure the model is (0–1), and where (0–1 of the frame). */
data class Detection(val label: String, val confidence: Double, val x1: Double, val y1: Double, val x2: Double, val y2: Double)

fun interface ObjectDetector {
    fun detect(frame: Frame): List<Detection>
}

/**
 * Finds everyday objects (people, cars, motorbikes, bicycles, buses, dogs… the 80 COCO kinds) with
 * a YOLOX model (Megvii, Apache 2.0), run on the CPU with ONNX Runtime. The model file is
 * VISION_MODEL, e.g. yolox_s.onnx from the YOLOX releases on GitHub (see server/README.md).
 *
 * How it works: the frame is shrunk to fit a 640×640 square (the rest is grey), the network
 * scores 8,400 boxes at three sizes, and the overlapping boxes for the same thing are merged.
 */
class YoloxDetector(
    modelFile: Path,
    threads: Int = maxOf(1, Runtime.getRuntime().availableProcessors() / 2),
    private val minConfidence: Double = 0.35,
) : ObjectDetector, AutoCloseable {
    private val env = OrtEnvironment.getEnvironment()
    private val session: OrtSession = env.createSession(
        modelFile.toString(),
        OrtSession.SessionOptions().apply { setIntraOpNumThreads(threads) },
    )
    private val inputName = session.inputNames.first()
    private val size: Int = (session.inputInfo.values.first().info as ai.onnxruntime.TensorInfo).shape.last().toInt().takeIf { it > 0 } ?: 640

    override fun detect(frame: Frame): List<Detection> {
        val ratio = min(size.toDouble() / frame.width, size.toDouble() / frame.height)
        val input = letterbox(frame, size, ratio)
        val raw = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), longArrayOf(1, 3, size.toLong(), size.toLong())).use { tensor ->
            session.run(mapOf(inputName to tensor)).use { result ->
                @Suppress("UNCHECKED_CAST")
                (result.get(0).value as Array<Array<FloatArray>>)[0]
            }
        }
        return decode(raw, size, ratio, frame.width, frame.height, minConfidence)
    }

    override fun close() {
        session.close()
    }

    companion object {
        /** The 80 COCO object kinds, in the model's order. */
        val LABELS = listOf(
            "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat", "traffic light",
            "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat", "dog", "horse", "sheep", "cow",
            "elephant", "bear", "zebra", "giraffe", "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee",
            "skis", "snowboard", "sports ball", "kite", "baseball bat", "baseball glove", "skateboard", "surfboard",
            "tennis racket", "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
            "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair", "couch",
            "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse", "remote", "keyboard", "cell phone",
            "microwave", "oven", "toaster", "sink", "refrigerator", "book", "clock", "vase", "scissors", "teddy bear",
            "hair drier", "toothbrush",
        )

        /**
         * The model's input: the picture scaled by [ratio] into the top-left of a [size]² grey
         * square, as blue, green, red planes of 0–255 values (how YOLOX was trained).
         */
        fun letterbox(frame: Frame, size: Int, ratio: Double): FloatArray {
            val out = FloatArray(3 * size * size) { 114f }
            val w = (frame.width * ratio).toInt().coerceIn(1, size)
            val h = (frame.height * ratio).toInt().coerceIn(1, size)
            val plane = size * size
            for (y in 0 until h) {
                val sy = min(frame.height - 1, (y / ratio).toInt())
                for (x in 0 until w) {
                    val sx = min(frame.width - 1, (x / ratio).toInt())
                    val p = (sy * frame.width + sx) * 3
                    val o = y * size + x
                    out[o] = (frame.rgb[p + 2].toInt() and 0xFF).toFloat()             // blue
                    out[plane + o] = (frame.rgb[p + 1].toInt() and 0xFF).toFloat()     // green
                    out[2 * plane + o] = (frame.rgb[p].toInt() and 0xFF).toFloat()     // red
                }
            }
            return out
        }

        /**
         * Turns the network's raw rows (x, y, w, h, objectness, 80 class scores per box, on grids
         * of 8, 16 and 32 pixels) into boxes in 0–1 frame coordinates, keeping the best of
         * overlapping boxes of the same kind.
         */
        fun decode(raw: Array<FloatArray>, size: Int, ratio: Double, width: Int, height: Int, minConfidence: Double): List<Detection> {
            val candidates = mutableListOf<Detection>()
            var row = 0
            for (stride in intArrayOf(8, 16, 32)) {
                val cells = size / stride
                for (gy in 0 until cells) for (gx in 0 until cells) {
                    val r = raw.getOrNull(row++) ?: break
                    val objectness = r[4]
                    if (objectness < minConfidence) continue
                    var best = 0
                    for (c in 1 until LABELS.size) if (r[5 + c] > r[5 + best]) best = c
                    val score = objectness * r[5 + best]
                    if (score < minConfidence) continue
                    val cx = (r[0] + gx) * stride
                    val cy = (r[1] + gy) * stride
                    val bw = exp(r[2].toDouble()) * stride
                    val bh = exp(r[3].toDouble()) * stride
                    candidates += Detection(
                        LABELS[best], score.toDouble(),
                        ((cx - bw / 2) / ratio / width).coerceIn(0.0, 1.0),
                        ((cy - bh / 2) / ratio / height).coerceIn(0.0, 1.0),
                        ((cx + bw / 2) / ratio / width).coerceIn(0.0, 1.0),
                        ((cy + bh / 2) / ratio / height).coerceIn(0.0, 1.0),
                    )
                }
            }
            return nonMaxSuppression(candidates, 0.45)
        }

        /**
         * Of boxes of the same kind that overlap a lot, keep the most confident. And one thing
         * gets one name: when the model can't decide between two kinds for the same box (a big
         * SUV as both "car" and "truck"), boxes almost on top of each other keep the surer name.
         */
        fun nonMaxSuppression(boxes: List<Detection>, maxOverlap: Double, sameThingOverlap: Double = SAME_THING_OVERLAP): List<Detection> {
            val kept = mutableListOf<Detection>()
            for (b in boxes.sortedByDescending { it.confidence }) {
                val duplicate = kept.any { k ->
                    val overlap = iou(k, b)
                    (k.label == b.label && overlap > maxOverlap) || overlap > sameThingOverlap
                }
                if (!duplicate) kept += b
            }
            return kept
        }

        /** Boxes of different kinds overlapping this much are the same thing seen two ways. */
        const val SAME_THING_OVERLAP = 0.7

        fun iou(a: Detection, b: Detection): Double {
            val w = max(0.0, min(a.x2, b.x2) - max(a.x1, b.x1))
            val h = max(0.0, min(a.y2, b.y2) - max(a.y1, b.y1))
            val inter = w * h
            val union = (a.x2 - a.x1) * (a.y2 - a.y1) + (b.x2 - b.x1) * (b.y2 - b.y1) - inter
            return if (union <= 0) 0.0 else inter / union
        }
    }
}

/**
 * Finds small, far-away things too. The model sees a 640 px picture, where a bike down the road
 * is a few pixels. So besides the whole frame it also looks at overlapping square tiles of a
 * bigger copy (the frame is 1280 px on the long side; each tile is the short side square), where
 * the same bike is about twice as big. The finds are put back into whole-frame coordinates and
 * merged with the whole-frame ones.
 */
class TiledDetector(private val inner: ObjectDetector, private val overlap: Double = 0.25) : ObjectDetector {
    override fun detect(frame: Frame): List<Detection> = detect(frame, inner.detect(frame))

    /** Like [detect], reusing the whole-frame result the caller already has. */
    fun detect(frame: Frame, whole: List<Detection>): List<Detection> {
        val tiles = tiles(frame.width, frame.height, overlap)
        if (tiles.size <= 1) return whole
        val found = whole.toMutableList()
        for ((x, y, side) in tiles) {
            val tile = crop(frame, x, y, side, side)
            for (d in inner.detect(tile)) {
                found += Detection(
                    d.label, d.confidence,
                    (x + d.x1 * side) / frame.width, (y + d.y1 * side) / frame.height,
                    (x + d.x2 * side) / frame.width, (y + d.y2 * side) / frame.height,
                )
            }
        }
        // A thing cut by a tile edge shows up twice (part and whole): keep the surer, bigger find.
        return YoloxDetector.nonMaxSuppression(found, 0.45).let { mergeContained(it) }
    }

    companion object {
        /** Squares of the short side, along the long side, overlapping by at least [overlap]. */
        fun tiles(width: Int, height: Int, overlap: Double): List<Triple<Int, Int, Int>> {
            val side = minOf(width, height)
            val long = maxOf(width, height)
            if (long <= side * 1.15) return emptyList() // already about square: the whole frame is enough
            val step = side * (1 - overlap)
            val count = maxOf(2, kotlin.math.ceil((long - side) / step).toInt() + 1)
            return (0 until count).map { i ->
                val at = ((long - side).toDouble() * i / (count - 1)).toInt()
                if (width >= height) Triple(at, 0, side) else Triple(0, at, side)
            }
        }

        fun crop(frame: Frame, x: Int, y: Int, w: Int, h: Int): Frame {
            val out = ByteArray(w * h * 3)
            for (row in 0 until h) {
                System.arraycopy(frame.rgb, ((y + row) * frame.width + x) * 3, out, row * w * 3, w * 3)
            }
            return Frame(w, h, out)
        }

        /** A box mostly inside a surer box of the same kind is the same thing seen at a tile edge. */
        fun mergeContained(boxes: List<Detection>): List<Detection> {
            val kept = mutableListOf<Detection>()
            for (b in boxes.sortedByDescending { it.confidence }) {
                val inside = kept.any { k ->
                    k.label == b.label && run {
                        val w = maxOf(0.0, minOf(k.x2, b.x2) - maxOf(k.x1, b.x1))
                        val h = maxOf(0.0, minOf(k.y2, b.y2) - maxOf(k.y1, b.y1))
                        val area = (b.x2 - b.x1) * (b.y2 - b.y1)
                        area > 0 && w * h / area > 0.7
                    }
                }
                if (!inside) kept += b
            }
            return kept
        }
    }
}
