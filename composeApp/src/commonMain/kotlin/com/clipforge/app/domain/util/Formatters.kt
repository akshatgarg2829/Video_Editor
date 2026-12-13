package com.clipforge.app.domain.util

import com.clipforge.app.strings.Strings
import kotlin.math.roundToInt

/** 624 → "10:24", 2910 → "48:30", 3725 → "1:02:05". */
fun formatDuration(totalSeconds: Int): String {
    val s = totalSeconds.coerceAtLeast(0)
    val hours = s / 3600
    val minutes = (s % 3600) / 60
    val seconds = s % 60
    val ss = seconds.toString().padStart(2, '0')
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$ss" else "$minutes:$ss"
}

/** 2_400_000_000 → "2.4 GB", 850_000_000 → "850 MB". Decimal units, like phone storage settings. */
fun formatBytes(bytes: Long): String {
    val gb = bytes / 1_000_000_000.0
    if (gb >= 1) return Strings.Units.gigabytes(oneDecimal(gb))
    val mb = bytes / 1_000_000.0
    return Strings.Units.megabytes(mb.roundToInt())
}

/** Rounds to one decimal and drops a trailing ".0": 1.25 → "1.3", 2.0 → "2". */
fun oneDecimal(value: Double): String {
    val rounded = (value * 10).roundToInt()
    return if (rounded % 10 == 0) "${rounded / 10}" else "${rounded / 10}.${rounded % 10}"
}

/** "gameplay_raw_0412.mp4" → "Gameplay raw 0412". */
fun titleFromFileName(fileName: String): String {
    val base = fileName.substringBeforeLast('.', fileName)
    val words = base.replace('_', ' ').replace('-', ' ').split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return Strings.Units.UNTITLED_PROJECT
    return words.joinToString(" ").replaceFirstChar { it.uppercase() }
}

fun pluralize(count: Int, singular: String, plural: String = singular + "s"): String =
    Strings.Units.count(count, singular, plural)

/** Greeting for the dashboard, by local hour (0–23). */
fun greetingFor(hour: Int): String = when (hour) {
    in 5..11 -> Strings.Greeting.MORNING
    in 12..16 -> Strings.Greeting.AFTERNOON
    else -> Strings.Greeting.EVENING
}
