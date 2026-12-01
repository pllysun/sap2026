package edu.csuft.sap.data.schedule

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
    val reversed = startDefault != null && endDefault != null && startDefault.node > endDefault.node
    val nodes = if (!reversed && startDefault != null && endDefault != null) startDefault.node..endDefault.node else null
    if (reversed) return PortalCourseTiming(null, CourseTime(portalStart, portalEnd))

    return PortalCourseTiming(
        nodes,
        CourseTime(
            startDefault?.customizedIn(periods)?.start?.let(::parseCourseClockTime)
                ?: portalStart ?: startDefault?.start?.let(::parseCourseClockTime),
            endDefault?.customizedIn(periods)?.end?.let(::parseCourseClockTime)
                ?: portalEnd ?: endDefault?.end?.let(::parseCourseClockTime),
        ),
    )
}

private fun Period.customizedIn(periods: List<Period>): Period? =
    periods.firstOrNull { it.node == node }?.takeUnless {
        parseCourseClockTime(it.start) == parseCourseClockTime(start) &&
            parseCourseClockTime(it.end) == parseCourseClockTime(end)
    }

internal fun parseCourseClockTime(value: String): LocalTime? {
    val text = value.trim()
    val normalized = if (text.getOrNull(1) == ':') "0$text" else text
    return runCatching { LocalTime.parse(normalized) }.getOrNull()
}
