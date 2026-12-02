package edu.csuft.sap.data.schedule

import java.time.LocalDate
import java.time.LocalTime

data class CourseTime(val start: LocalTime?, val end: LocalTime?) {
    fun label(): String = listOfNotNull(start, end).distinct().joinToString("–")

    internal companion object {
        fun fromPeriods(startNode: Int, endNode: Int, periods: List<Period> = Periods.current) = CourseTime(
            Periods.period(startNode, periods)?.start?.let(::parseCourseClockTime),
            Periods.period(endNode, periods)?.end?.let(::parseCourseClockTime),
        )
    }
}

internal fun ResolvedPortalCourse.dateIn(week: PortalWeek): LocalDate? =
    override?.edit?.let { week.monday.plusDays((it.day - 1).coerceIn(0, 6).toLong()) }
        ?: runCatching { LocalDate.parse(base.date.trim()) }.getOrNull()

internal fun ResolvedPortalCourse.courseTime(periods: List<Period>): CourseTime {
    val original = base.resolveTiming(periods)
    val edit = override?.edit ?: return original.time
    val edited = CourseTime.fromPeriods(edit.startNode, edit.endNode, periods)
    return CourseTime(
        if (original.nodes?.first == edit.startNode) original.time.start else edited.start,
        if (original.nodes?.last == edit.endNode) original.time.end else edited.end,
    )
}

internal data class PortalCourseTiming(val nodes: IntRange?, val time: CourseTime)

private val sectionRange = Regex("""^\s*(?:第\s*)?(\d+)\s*(?:[-~至—－～]\s*(\d+))?\s*节?\s*$""")

internal fun PortalCourse.resolveTiming(periods: List<Period> = Periods.current): PortalCourseTiming {
    val sections = sectionRange.matchEntire(sections)?.groupValues
    val portalStart = parseCourseClockTime(startTime)
    val portalEnd = parseCourseClockTime(endTime)
    val start = sections?.get(1)?.toIntOrNull() ?: startNode ?: startTime.toIntOrNull()
        ?: Periods.FULL_TEMPLATE.firstOrNull { parseCourseClockTime(it.start) == portalStart }?.node
    val end = if (sections != null) {
        sections[2].toIntOrNull() ?: start
    } else {
        endNode ?: endTime.toIntOrNull()
            ?: Periods.FULL_TEMPLATE.firstOrNull { parseCourseClockTime(it.end) == portalEnd }?.node
    }
    val startDefault = Periods.FULL_TEMPLATE.getOrNull((start ?: 0) - 1)
    val endDefault = Periods.FULL_TEMPLATE.getOrNull((end ?: 0) - 1)
    val nodes = if (startDefault != null && endDefault != null && startDefault.node <= endDefault.node) {
        startDefault.node..endDefault.node
    } else {
        null
    }
    if (nodes == null || startDefault == null || endDefault == null) {
        return PortalCourseTiming(null, CourseTime(portalStart, portalEnd))
    }

    return PortalCourseTiming(
        nodes,
        CourseTime(
            startDefault.customizedStartIn(periods)
                ?: portalStart ?: parseCourseClockTime(startDefault.start),
            endDefault.customizedEndIn(periods)
                ?: portalEnd ?: parseCourseClockTime(endDefault.end),
        ),
    )
}

private fun Period.customizedStartIn(periods: List<Period>): LocalTime? {
    val defaultStart = parseCourseClockTime(start)
    return periods.firstOrNull { it.node == node }
        ?.let { parseCourseClockTime(it.start) }
        ?.takeUnless { it == defaultStart }
}

private fun Period.customizedEndIn(periods: List<Period>): LocalTime? {
    val defaultEnd = parseCourseClockTime(end)
    return periods.firstOrNull { it.node == node }
        ?.let { parseCourseClockTime(it.end) }
        ?.takeUnless { it == defaultEnd }
}

internal fun parseCourseClockTime(value: String): LocalTime? {
    val text = value.trim()
    val normalized = if (text.getOrNull(1) == ':') "0$text" else text
    return runCatching { LocalTime.parse(normalized) }.getOrNull()
}
