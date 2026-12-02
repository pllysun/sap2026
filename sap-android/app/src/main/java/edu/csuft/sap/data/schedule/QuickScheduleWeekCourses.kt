package edu.csuft.sap.data.schedule

import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.LocalDate
import java.time.LocalTime
import java.time.temporal.ChronoUnit

internal data class QuickScheduleWeekDisplay(
    val teachingWeek: Int?,
    val editorWeek: Int,
    val hasCalendar: Boolean,
    val placed: List<DisplayCourse>,
    val unslottedPortal: List<PortalCourse>,
)

internal object QuickScheduleWeekCourses {
    private val sectionRange = Regex("""^\s*(\d+)\s*(?:[-~至—－]\s*(\d+))?\s*节?\s*$""")

    /**
     * Resolves the semester start date covering [week] from the shared academic calendar.
     * When the calendar has entries but [week] falls outside every term's `1..totalWeeks`
     * (e.g. vacation or post-term week), returns the nearest term's start date so callers can
     * distinguish an out-of-term week from a missing calendar.
     */
    fun resolveSemesterStartDate(
        calendarDates: Map<String, String>,
        week: PortalWeek,
        totalWeeks: Int = 20,
    ): String? {
        val maxWeeks = totalWeeks.coerceAtLeast(1)
        val parsed = calendarDates.values.mapNotNull { iso -> WeekUtil.parseDate(iso)?.let { iso to it } }
        if (parsed.isEmpty()) return null
        val active = parsed.filter { (_, start) ->
            val weekNum = weekNumber(start, week.monday)
            weekNum != null && weekNum in 1..maxWeeks
        }.maxByOrNull { (_, start) -> start }
        if (active != null) return active.first
        return parsed.minByOrNull { (_, start) -> kotlin.math.abs(ChronoUnit.DAYS.between(start, week.monday)) }?.first
    }

    fun build(
        week: PortalWeek,
        portalCourses: List<PortalCourse>,
        customCourses: List<CustomCourse>,
        semesterStartDate: String? = null,
        totalWeeks: Int = 20,
        showNonWeek: Boolean = false,
        anchorWeek: PortalWeek? = null,
    ): QuickScheduleWeekDisplay {
        val maxWeeks = totalWeeks.coerceAtLeast(1)
        val startDate = WeekUtil.parseDate(semesterStartDate)
        val hasCalendar = startDate != null
        val teachingWeek = if (startDate != null) {
            weekNumber(startDate, week.monday)?.takeIf { it in 1..maxWeeks }
        } else {
            anchorWeek?.let { anchor ->
                (ChronoUnit.WEEKS.between(anchor.monday, week.monday).toInt() + 1).takeIf { it in 1..maxWeeks }
            }
        }
        val editorWeek = (teachingWeek ?: 1).coerceIn(1, maxWeeks)

        val placedPortal = mutableListOf<DisplayCourse>()
        val unslotted = mutableListOf<PortalCourse>()
        for (course in portalCourses) {
            val display = course.toDisplayCourse(teachingWeek.takeIf { hasCalendar })
            if (display != null) placedPortal += display else unslotted += course
        }

        val placedCustom = customCourses.mapNotNull { course ->
            val display = course.toDisplayCourse()
            val thisWeek = isCustomCourseActive(display, hasCalendar, teachingWeek, editorWeek, anchorWeek != null)
            when {
                thisWeek -> display.copy(isThisWeek = true)
                showNonWeek -> display.copy(isThisWeek = false)
                else -> null
            }
        }

        return QuickScheduleWeekDisplay(
            teachingWeek = teachingWeek.takeIf { hasCalendar },
            editorWeek = editorWeek,
            hasCalendar = hasCalendar,
            placed = placedPortal + placedCustom,
            unslottedPortal = unslotted,
        )
    }

    fun slotCourses(
        display: QuickScheduleWeekDisplay,
        customCourses: List<CustomCourse>,
        clicked: DisplayCourse,
        showOtherWeekInDetail: Boolean = true,
        anchorWeekUsed: Boolean = false,
    ): List<DisplayCourse> {
        val portalMatches = display.placed.filter { course ->
            !course.isCustom && course.overlapsSlot(clicked)
        }
        val customMatches = customCourses.mapNotNull { course ->
            val item = course.toDisplayCourse()
            if (!item.overlapsSlot(clicked)) return@mapNotNull null
            val activeWeek = display.teachingWeek ?: if (!display.hasCalendar) display.editorWeek else null
            val thisWeek = isCustomCourseActive(item, display.hasCalendar, activeWeek, display.editorWeek, anchorWeekUsed)
            if (thisWeek || showOtherWeekInDetail) item.copy(isThisWeek = thisWeek) else null
        }
        return (portalMatches + customMatches)
            .sortedWith(compareByDescending<DisplayCourse> { it.isThisWeek }.thenBy { it.startNode })
    }

    fun portalTimeLabel(course: PortalCourse): String =
        listOf(course.startTime, course.endTime)
            .filter(String::isNotBlank)
            .map(::formatTime)
            .distinct()
            .joinToString("–")
            .ifBlank { course.sections }

    private fun weekNumber(start: LocalDate, target: LocalDate): Int? {
        val days = ChronoUnit.DAYS.between(start, target)
        return if (days < 0) null else (days / 7).toInt() + 1
    }

    private fun isCustomCourseActive(
        course: DisplayCourse,
        hasCalendar: Boolean,
        teachingWeek: Int?,
        editorWeek: Int,
        hasAnchor: Boolean,
    ): Boolean = when {
        teachingWeek != null -> course.occursInWeek(teachingWeek)
        hasCalendar || hasAnchor -> false
        else -> course.occursInWeek(editorWeek)
    }

    private fun DisplayCourse.overlapsSlot(other: DisplayCourse): Boolean =
        day == other.day && startNode <= other.endNode && other.startNode <= endNode

    private fun CustomCourse.toDisplayCourse() = DisplayCourse(
        name = name,
        teacher = teacher,
        location = location,
        day = day,
        startNode = startNode,
        endNode = endNode,
        weeks = weeks,
        colorIndex = colorIndex,
        isCustom = true,
        customId = id,
        customColor = customColor,
    )

    private fun PortalCourse.toDisplayCourse(teachingWeek: Int?): DisplayCourse? {
        val parsedDate = runCatching { LocalDate.parse(date) }.getOrNull() ?: return null
        val section = sectionRange.matchEntire(sections)?.groupValues
        val start = section?.get(1)?.toIntOrNull()
            ?: startTime.toIntOrNull()
            ?: Periods.FULL_TEMPLATE.firstOrNull { it.start == formatTime(startTime) }?.node
            ?: return null
        val end = if (section != null) {
            section[2].toIntOrNull() ?: start
        } else {
            endTime.toIntOrNull()
                ?: Periods.FULL_TEMPLATE.firstOrNull { it.end == formatTime(endTime) }?.node
                ?: return null
        }
        if (start !in 1..Periods.MAX_NODES || end !in start..Periods.MAX_NODES) return null
        val label = teachingWeek?.let { "第${it}周" } ?: date
        return DisplayCourse(
            name = name,
            teacher = teacher,
            location = location,
            day = parsedDate.dayOfWeek.value,
            startNode = start,
            endNode = end,
            weeks = listOfNotNull(teachingWeek),
            colorIndex = colorIndexOf(name),
            isCustom = false,
            weeksLabel = label,
            isThisWeek = true,
        )
    }

    private fun formatTime(value: String): String =
        runCatching { LocalTime.parse(value).toString().take(5) }.getOrDefault(value)
}
