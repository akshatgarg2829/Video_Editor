package com.clipforge.server.projects

import com.clipforge.server.auth.DemoUser
import org.slf4j.LoggerFactory
import java.time.Clock
import java.time.Duration
import java.time.temporal.ChronoUnit

/** Gives the demo account a few projects, so the Dashboard and Projects screens aren't empty. */
object DemoProjects {
    private val log = LoggerFactory.getLogger(DemoProjects::class.java)

    private data class Sample(
        val title: String,
        val type: ProjectType,
        val status: ProjectStatus,
        val duration: Int,
        val source: Int,
        val age: Duration,
        val aspectRatio: AspectRatio = AspectRatio.Landscape,
    )

    private val samples = listOf(
        Sample("Minecraft Hardcore Ep. 4", ProjectType.Gaming, ProjectStatus.Ready, 624, 2526, Duration.ofHours(2)),
        Sample("Morning Routine Vlog", ProjectType.YouTube, ProjectStatus.Ready, 768, 1940, Duration.ofMinutes(10)),
        Sample("Top 5 AI Tools — Shorts ×6", ProjectType.Shorts, ProjectStatus.Ready, 58, 1310, Duration.ofDays(1), AspectRatio.Portrait),
        Sample("Valorant Ace Montage", ProjectType.Gaming, ProjectStatus.Ready, 192, 3605, Duration.ofDays(3)),
        Sample("Creator Talk #12", ProjectType.Podcast, ProjectStatus.Ready, 2910, 4020, Duration.ofDays(5)),
        Sample("Budget Desk Setup 2026", ProjectType.YouTube, ProjectStatus.Draft, 1325, 1325, Duration.ofDays(7)),
    )

    /** Adds the samples only when the demo account has no projects at all. Safe to run on every start. */
    suspend fun ensureExist(projects: ProjectRepository, clock: Clock) {
        if (projects.listForUser(DemoUser.ID).isNotEmpty()) return
        val now = clock.instant().truncatedTo(ChronoUnit.MILLIS)
        samples.forEachIndexed { index, sample ->
            val time = now.minus(sample.age)
            projects.create(
                Project(
                    id = "prj_demo_${index + 1}",
                    userId = DemoUser.ID,
                    title = sample.title,
                    type = sample.type,
                    status = sample.status,
                    aspectRatio = sample.aspectRatio,
                    durationSeconds = sample.duration,
                    sourceDurationSeconds = sample.source,
                    createdAt = time,
                    updatedAt = time,
                ),
            )
        }
        log.info("Added {} sample projects to the demo account", samples.size)
    }
}
