package com.clipforge.app.domain

import com.clipforge.app.domain.util.formatBytes
import com.clipforge.app.domain.util.formatDuration
import com.clipforge.app.domain.util.greetingFor
import com.clipforge.app.domain.util.oneDecimal
import com.clipforge.app.domain.util.pluralize
import com.clipforge.app.domain.util.relativeTimeLabel
import com.clipforge.app.domain.util.titleFromFileName
import com.clipforge.app.strings.Strings
import kotlin.test.Test
import kotlin.test.assertEquals

class FormattersTest {
    @Test fun formatsMinutesAndSeconds() {
        assertEquals("0:00", formatDuration(0))
        assertEquals("0:58", formatDuration(58))
        assertEquals("10:24", formatDuration(624))
        assertEquals("48:30", formatDuration(2910))
    }

    @Test fun formatsHours() = assertEquals("1:02:05", formatDuration(3725))

    @Test fun negativeDurationIsZero() = assertEquals("0:00", formatDuration(-5))

    @Test fun formatsBytes() {
        assertEquals("2.4 GB", formatBytes(2_400_000_000))
        assertEquals("1 GB", formatBytes(1_000_000_000))
        assertEquals("850 MB", formatBytes(850_000_000))
    }

    @Test fun oneDecimalDropsTrailingZero() {
        assertEquals("1.3", oneDecimal(1.25))
        assertEquals("2", oneDecimal(2.0))
        assertEquals("0.6", oneDecimal(0.62))
    }

    @Test fun titleFromFileName() {
        assertEquals("Gameplay raw 0412", titleFromFileName("gameplay_raw_0412.mp4"))
        assertEquals("My vlog final", titleFromFileName("my-vlog--final.MOV"))
        assertEquals(Strings.Units.UNTITLED_PROJECT, titleFromFileName(".mp4"))
        assertEquals("Clip", titleFromFileName("clip"))
    }

    @Test fun pluralizes() {
        assertEquals("1 video", pluralize(1, "video"))
        assertEquals("0 videos", pluralize(0, "video"))
        assertEquals("3 platforms", pluralize(3, "platform"))
    }

    @Test fun greetingByHour() {
        assertEquals(Strings.Greeting.MORNING, greetingFor(5))
        assertEquals(Strings.Greeting.MORNING, greetingFor(11))
        assertEquals(Strings.Greeting.AFTERNOON, greetingFor(12))
        assertEquals(Strings.Greeting.EVENING, greetingFor(17))
        assertEquals(Strings.Greeting.EVENING, greetingFor(2))
    }

    @Test fun relativeTimeLabels() {
        assertEquals(Strings.Common.JUST_NOW, relativeTimeLabel(30))
        assertEquals(Strings.Common.JUST_NOW, relativeTimeLabel(-5)) // phone clock slightly behind
        assertEquals("10 min ago", relativeTimeLabel(600))
        assertEquals("2h ago", relativeTimeLabel(2 * 3600 + 59))
        assertEquals("Yesterday", relativeTimeLabel(30 * 3600))
        assertEquals("3 days ago", relativeTimeLabel(3 * 86_400))
        assertEquals("1 week ago", relativeTimeLabel(7 * 86_400))
        assertEquals("3 weeks ago", relativeTimeLabel(22 * 86_400))
        assertEquals("2 months ago", relativeTimeLabel(65 * 86_400))
    }
}
