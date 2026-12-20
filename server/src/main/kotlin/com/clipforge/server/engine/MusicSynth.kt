package com.clipforge.server.engine

import java.io.BufferedOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Writes an original background track: royalty-free because it's composed right here, note by
 * note, so it's safe to publish on YouTube (no Content ID claims).
 *
 * A four-chord loop (a common pop progression), with the mood setting the speed and the
 * instruments: Energetic has drums, bass and chord stabs; Chill has a soft beat and warm chords;
 * Calm is slow chords only. The track fades in and out and is mixed quietly under the video
 * (the renderer also lowers it while someone talks).
 */
object MusicSynth {
    private const val RATE = 22050

    // Chord roots and their notes (MIDI numbers): Am – F – C – G, or Cmaj7 – Am7 – Fmaj7 – G for chill moods.
    private val POP = listOf(listOf(57, 60, 64), listOf(53, 57, 60), listOf(48, 52, 55), listOf(55, 59, 62))
    private val JAZZY = listOf(listOf(48, 52, 55, 59), listOf(57, 60, 64, 67), listOf(53, 57, 60, 64), listOf(55, 59, 62, 65))

    /** The tempo of each mood's music: a montage cuts on these beats (the first beat is at 0). */
    fun bpm(mood: MusicMood): Double = when (mood) {
        MusicMood.Energetic -> 124.0
        MusicMood.Chill -> 86.0
        MusicMood.Calm -> 68.0
    }

    fun write(file: Path, seconds: Double, mood: MusicMood, seed: Int = 7) {
        val total = (seconds * RATE).toInt().coerceAtLeast(RATE)
        val bpm = bpm(mood)
        val chords = if (mood == MusicMood.Energetic) POP else JAZZY
        val beat = 60.0 / bpm
        val bar = beat * 4
        val random = Random(seed)
        val noise = FloatArray(RATE / 10) { random.nextFloat() * 2 - 1 }

        Files.newOutputStream(file).use { raw ->
            val out = BufferedOutputStream(raw, 1 shl 16)
            out.write(header(total))
            val buf = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            for (n in 0 until total) {
                val t = n.toDouble() / RATE
                val chord = chords[((t / bar).toInt()) % chords.size]
                val inBar = t % bar
                val inBeat = t % beat
                var s = 0.0

                // Chords: soft sine pads, slowly swelling each bar.
                val padEnv = min(1.0, inBar / 0.6) * (0.85 + 0.15 * sin(2 * PI * t * 0.25))
                for (note in chord) s += 0.06 * padEnv * sin(2 * PI * freq(note) * t) + 0.02 * padEnv * sin(2 * PI * freq(note + 12) * t)

                when (mood) {
                    MusicMood.Energetic -> {
                        // Kick on every beat, hi-hat on the off-beats, bass on the root in eighths, a chord stab on beat 2 and 4.
                        s += kick(inBeat) * 0.55
                        val eighth = beat / 2
                        val inEighth = t % eighth
                        if (((t / eighth).toInt()) % 2 == 1) s += hat(inEighth, noise, n) * 0.12
                        s += 0.16 * exp(-inEighth * 6) * square(freq(chord[0] - 12) * t)
                        val beatIndex = ((inBar / beat).toInt())
                        if (beatIndex == 1 || beatIndex == 3) for (note in chord) s += 0.05 * exp(-inBeat * 8) * sin(2 * PI * freq(note + 12) * t)
                    }
                    MusicMood.Chill -> {
                        val beatIndex = ((inBar / beat).toInt())
                        if (beatIndex == 0 || beatIndex == 2) s += kick(inBeat) * 0.35
                        if (beatIndex == 1 || beatIndex == 3) s += hat(inBeat, noise, n) * 0.10
                        s += 0.12 * exp(-inBeat * 2.5) * sin(2 * PI * freq(chord[0] - 12) * t)
                    }
                    MusicMood.Calm -> {
                        // A slow arpeggio over the pads.
                        val step = beat
                        val note = chord[((t / step).toInt()) % chord.size] + 12
                        s += 0.07 * exp(-(t % step) * 1.5) * sin(2 * PI * freq(note) * t)
                    }
                }
                // Fade in over 1.5 s and out over 3 s.
                val fade = min(1.0, t / 1.5) * min(1.0, (seconds - t) / 3.0).coerceAtLeast(0.0)
                val sample = (s * fade).coerceIn(-1.0, 1.0)
                buf.clear()
                buf.putShort((sample * 32767 * 0.9).toInt().toShort())
                out.write(buf.array())
            }
            out.flush()
        }
    }

    private fun freq(midi: Int) = 440.0 * Math.pow(2.0, (midi - 69) / 12.0)

    /** A bass drum: a falling pitch with a quick decay. */
    private fun kick(t: Double): Double {
        if (t > 0.35) return 0.0
        val f = 50 + 90 * exp(-t * 30)
        return sin(2 * PI * f * t) * exp(-t * 9)
    }

    private fun hat(t: Double, noise: FloatArray, n: Int): Double =
        if (t > 0.06) 0.0 else noise[n % noise.size] * exp(-t * 70)

    private fun square(phase: Double) = if ((phase % 1.0) < 0.5) 0.6 else -0.6

    /** A WAV file header: 16-bit mono PCM. */
    private fun header(samples: Int): ByteArray {
        val dataBytes = samples * 2
        val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + dataBytes); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1); b.putInt(RATE); b.putInt(RATE * 2)
        b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(dataBytes)
        return b.array()
    }
}
