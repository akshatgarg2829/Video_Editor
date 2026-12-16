package com.clipforge.server.reports

import com.clipforge.server.jobs.EditJob
import com.clipforge.server.jobs.JobKind
import com.clipforge.server.jobs.JobRepository
import com.clipforge.server.jobs.JobStatus
import com.clipforge.server.media.MediaRepository
import com.clipforge.server.projects.AspectRatio
import com.clipforge.server.projects.ProjectType
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Clock
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

@Serializable
enum class ReportPeriod { @SerialName("week") Week, @SerialName("month") Month, @SerialName("year") Year }

@Serializable data class ChartPointDto(val label: String, val value: Int)
@Serializable data class KpiDto(val label: String, val value: String, val note: String)
@Serializable data class TypeCountDto(val type: ProjectType, val count: Int)

/** Reply to `GET /api/v1/reports?period=week|month|year`. */
@Serializable
data class ReportDto(
    val period: ReportPeriod,
    val chartTitle: String,
    val chart: List<ChartPointDto>,
    val kpis: List<KpiDto>,
    val editsByType: List<TypeCountDto>,
    val storageUsedGb: Double,
    val storageTotalGb: Double,
)

/** Reply to `GET /api/v1/me/usage`: the plan, and how much of this month's AI minutes are used. */
@Serializable
data class UsageDto(
    val plan: String,
    val minutesUsed: Int,
    val minutesTotal: Int,
    val renews: String,
    val storageUsedGb: Double,
    val storageTotalGb: Double,
)

/**
 * Numbers for the Reports screen, the dashboard and the plan card, all counted from the user's
 * real edits: how many, how much footage, how much dead time was cut, Shorts made, render time.
 */
class ReportService(
    private val jobs: JobRepository,
    private val media: MediaRepository,
    private val clock: Clock,
    /** The user's plan and minutes; null (tests) means the Free plan's numbers. */
    private val meter: com.clipforge.server.account.UsageMeter? = null,
) {
    suspend fun report(userId: String, period: ReportPeriod): ReportDto {
        val today = LocalDate.now(clock.withZone(ZoneOffset.UTC))
        val (from, buckets) = buckets(period, today)
        val previousFrom = when (period) {
            ReportPeriod.Week -> from.minusDays(7)
            ReportPeriod.Month -> from.minusMonths(1)
            ReportPeriod.Year -> from.minusYears(1)
        }
        val all = jobs.listForUser(userId, previousFrom.atStartOfDay().toInstant(ZoneOffset.UTC))
            .filter { it.kind == JobKind.Edit && it.status == JobStatus.Done }
        val current = all.filter { !it.createdAt.isBefore(from.atStartOfDay().toInstant(ZoneOffset.UTC)) }
        val previous = all - current.toSet()

        val chart = buckets.map { (label, range) ->
            ChartPointDto(label, current.count { it.createdAt.atZone(ZoneOffset.UTC).toLocalDate() in range })
        }
        val cutSeconds = current.sumOf { job -> job.summary?.let { (it.sourceSeconds - it.outputSeconds).coerceAtLeast(0.0) } ?: 0.0 }
        val footageSeconds = current.sumOf { it.summary?.sourceSeconds ?: 0.0 }
        val shorts = current.count { it.type == ProjectType.Shorts || it.aspectRatio == AspectRatio.Portrait }
        val renders = current.mapNotNull { j -> if (j.startedAt != null && j.finishedAt != null) Duration.between(j.startedAt, j.finishedAt).seconds else null }
        val periodWord = when (period) { ReportPeriod.Week -> "week"; ReportPeriod.Month -> "month"; ReportPeriod.Year -> "year" }
        val diff = current.size - previous.size
        val storage = storageGb(userId)

        return ReportDto(
            period = period,
            chartTitle = when (period) { ReportPeriod.Week -> "Edits per day"; ReportPeriod.Month -> "Edits per week"; ReportPeriod.Year -> "Edits per month" },
            chart = chart,
            kpis = listOf(
                KpiDto("Videos edited", current.size.toString(), (if (diff >= 0) "+$diff" else "$diff") + " vs last $periodWord"),
                KpiDto("Dead time cut", minutes(cutSeconds), "from ${minutes(footageSeconds)} of footage"),
                KpiDto("Shorts made", shorts.toString(), "vertical edits this $periodWord"),
                KpiDto("Avg. render", if (renders.isEmpty()) "–" else "%.1f min".format(Locale.ROOT, renders.average() / 60), "per video"),
            ),
            editsByType = ProjectType.entries.map { t -> TypeCountDto(t, current.count { it.type == t }) },
            storageUsedGb = storage,
            storageTotalGb = FREE_STORAGE_GB,
        )
    }

    suspend fun usage(userId: String): UsageDto {
        val today = LocalDate.now(clock.withZone(ZoneOffset.UTC))
        val monthStart = today.withDayOfMonth(1)
        val used = jobs.listForUser(userId, monthStart.atStartOfDay().toInstant(ZoneOffset.UTC))
            .filter { it.kind == JobKind.Edit && it.status == JobStatus.Done }
            .sumOf { it.summary?.sourceSeconds ?: 0.0 }
        val renews = monthStart.plusMonths(1)
        val plan = meter?.plan(userId) ?: com.clipforge.server.account.Plan.Free
        return UsageDto(
            plan = plan.label,
            minutesUsed = meter?.minutesUsed(userId) ?: (used / 60).roundToInt(),
            minutesTotal = plan.monthlyMinutes,
            renews = "Renews ${renews.dayOfMonth} ${renews.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)}",
            storageUsedGb = storageGb(userId),
            storageTotalGb = plan.storageGb.toDouble(),
        )
    }

    private suspend fun storageGb(userId: String): Double {
        val bytes = media.listForUser(userId).sumOf { it.sizeBytes }
        return (bytes / 1_000_000_000.0 * 100).roundToInt() / 100.0
    }

    private fun minutes(seconds: Double): String {
        val m = seconds / 60
        return when {
            m >= 60 -> "%.1fh".format(Locale.ROOT, m / 60)
            m >= 1 -> "${m.roundToInt()} min"
            else -> "${seconds.roundToInt()} s"
        }
    }

    /** The chart's bars: days of this week, weeks of the last month, or months of this year. */
    private fun buckets(period: ReportPeriod, today: LocalDate): Pair<LocalDate, List<Pair<String, ClosedRange<LocalDate>>>> = when (period) {
        ReportPeriod.Week -> {
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            monday to (0L..6L).map { d ->
                val day = monday.plusDays(d)
                day.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) to (day..day)
            }
        }
        ReportPeriod.Month -> {
            val start = today.minusDays(27)
            start to (0L..3L).map { w -> "W${w + 1}" to (start.plusDays(w * 7)..start.plusDays(w * 7 + 6)) }
        }
        ReportPeriod.Year -> {
            val start = today.withDayOfYear(1)
            start to (0L..11L).map { m ->
                val first = start.plusMonths(m)
                first.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH) to (first..first.plusMonths(1).minus(1, ChronoUnit.DAYS))
            }
        }
    }

    companion object {
        const val FREE_MINUTES = 120
        const val FREE_STORAGE_GB = 10.0
    }
}
