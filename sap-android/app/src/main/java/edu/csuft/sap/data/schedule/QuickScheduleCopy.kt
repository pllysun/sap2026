package edu.csuft.sap.data.schedule

import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

internal data class QuickScheduleCopy(
    val id: String,
    val name: String,
    val weeks: List<QuickScheduleCopyWeek>,
) {
    val coverageLabel: String
        get() {
            val teachingWeeks = weeks.mapNotNull { it.teachingWeek }
            val range = if (teachingWeeks.isNotEmpty()) {
                WeekUtil.formatWeeks(teachingWeeks).replace(",", "、")
            } else {
                weeks.single().dateRange
            }
            return "覆盖 $range（共 ${weeks.size} 周）"
        }
}

internal data class QuickScheduleCopyWeek(
    val monday: String,
    val teachingWeek: Int?,
    val courses: List<QuickScheduleCopyCourse>,
) {
    val dates: PortalWeek get() = PortalWeek(LocalDate.parse(monday))
    val dateRange: String get() = "$monday 至 ${dates.sunday}"
    val label: String get() = teachingWeek?.let { "第 $it 周" } ?: dateRange
}

internal data class QuickScheduleCopyCourse(
    val course: CustomCourse,
    val portalTime: String? = null,
)

internal fun buildQuickScheduleCopy(
    calendar: QuickCalendarDisplay,
    displayedWeek: PortalWeek,
    anchorWeek: PortalWeek,
    snapshots: Map<String, PortalWeekSnapshot>,
    overridesByWeek: Map<String, List<PortalCourseOverride>>,
    customCourses: List<CustomCourse>,
): QuickScheduleCopy? {
    val start = calendar.startDate
    val weeks = snapshots.toSortedMap().mapNotNull { (monday, snapshot) ->
        val week = WeekUtil.parseDate(monday)?.let(::PortalWeek) ?: return@mapNotNull null
        val teachingWeek = start?.let { QuickScheduleCalendar.teachingWeekOf(it, week) }
        if (teachingWeek != null && teachingWeek !in 1..calendar.totalWeeks) return@mapNotNull null
        if (calendar.nextTermStart?.let { week.monday >= it } == true) return@mapNotNull null
        // Without a term boundary, the displayed week is the only unambiguous scope.
        if (start == null && week != displayedWeek) return@mapNotNull null

        val portal = resolvePortalWeek(snapshot.courses, overridesByWeek[monday].orEmpty())
            .visible.map { it.freeze() }
        val activeCustomIds = QuickScheduleWeekCourses.build(
            week = week,
            portalCourses = emptyList(),
            customCourses = customCourses,
            semesterStartDate = start?.toString(),
            totalWeeks = calendar.totalWeeks,
            anchorWeek = anchorWeek,
        ).placed.mapNotNull { it.customId }.toSet()
        val custom = customCourses.filter { it.id in activeCustomIds }.map {
            QuickScheduleCopyCourse(it.copy(id = UUID.randomUUID().toString(), weeks = emptyList()))
        }
        QuickScheduleCopyWeek(monday, teachingWeek, portal + custom)
    }
    if (weeks.isEmpty()) return null
    return QuickScheduleCopy(
        id = UUID.randomUUID().toString(),
        name = calendar.termLabel?.let { "$it 副本" } ?: "快速课表副本",
        weeks = weeks,
    )
}

private fun ResolvedPortalCourse.freeze(): QuickScheduleCopyCourse {
    val edit = override?.edit
    val range = base.portalNodeRange()
    val hasClockTimes = runCatching {
        LocalTime.parse(base.startTime.trim())
        LocalTime.parse(base.endTime.trim())
    }.isSuccess
    return QuickScheduleCopyCourse(
        course = CustomCourse(
            id = UUID.randomUUID().toString(),
            name = edit?.name ?: base.name,
            teacher = edit?.teacher ?: base.teacher,
            location = edit?.location ?: base.location,
            day = edit?.day ?: WeekUtil.parseDate(base.date)?.dayOfWeek?.value ?: 1,
            startNode = edit?.startNode ?: range?.first ?: 0,
            endNode = edit?.endNode ?: range?.second ?: 0,
            colorIndex = edit?.colorIndex ?: colorIndexOf(base.name),
            customColor = edit?.customColor,
        ),
        portalTime = QuickScheduleWeekCourses.portalTimeLabel(base).takeIf {
            edit == null && (range == null || hasClockTimes) && it.isNotBlank()
        },
    )
}
