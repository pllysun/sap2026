package edu.csuft.sap.widget

import edu.csuft.sap.data.schedule.CourseTime
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleCache
import edu.csuft.sap.data.schedule.QuickScheduleCalendar
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.data.schedule.courseTime
import edu.csuft.sap.data.schedule.dateIn
import edu.csuft.sap.data.schedule.resolvePortalWeek
import edu.csuft.sap.data.schedule.resolveTiming
import edu.csuft.sap.ui.theme.colorIndexOf
import java.time.LocalDate
import java.time.LocalTime

/** 当前学生的本机快照，按目标日期解析课表。 */
class QuickWidgetSchedule internal constructor(
    private val cache: QuickScheduleCache?,
    private val sharedCalendar: Map<String, String>,
    fallbackPeriods: List<Period>,
) {
    private val periods = cache?.periodTimes ?: fallbackPeriods

    internal fun isSynced(date: LocalDate): Boolean =
        cache?.weeks?.containsKey(PortalWeek.onDate(date).monday.toString()) == true

    internal fun teachingWeek(date: LocalDate): Int? =
        calendar(PortalWeek.onDate(date), date).let { it.teachingWeek.takeIf { _ -> it.inTermRange } }

    internal fun coursesOn(date: LocalDate, today: LocalDate): List<WidgetCourse> =
        coursesIn(PortalWeek.onDate(date), today).filter { it.day == date.dayOfWeek.value }

    internal fun coursesIn(week: PortalWeek, today: LocalDate): List<WidgetCourse> {
        val source = cache ?: return emptyList()
        val key = week.monday.toString()
        val snapshot = source.weeks[key] ?: return emptyList()
        val calendar = calendar(week, week.monday)
        val portal = resolvePortalWeek(snapshot.courses, source.overrides[key].orEmpty()).visible.mapNotNull { item ->
            val date = item.dateIn(week)?.takeIf { PortalWeek.onDate(it) == week } ?: return@mapNotNull null
            val edit = item.override?.edit
            val nodes = item.base.resolveTiming(periods).nodes
            WidgetCourse(
                day = date.dayOfWeek.value,
                startNode = edit?.startNode ?: nodes?.first ?: 0,
                endNode = edit?.endNode ?: nodes?.last ?: 0,
                name = edit?.name ?: item.base.name,
                location = edit?.location ?: item.base.location,
                teacher = edit?.teacher ?: item.base.teacher,
                weeks = emptyList(),
                colorIndex = edit?.colorIndex ?: colorIndexOf(item.base.name),
                timing = item.courseTime(periods),
            )
        }
        val custom = QuickScheduleWeekCourses.build(
            week = week,
            portalCourses = emptyList(),
            customCourses = source.customCourses,
            semesterStartDate = calendar.startDate?.toString(),
            totalWeeks = calendar.totalWeeks,
            anchorWeek = PortalWeek.onDate(today),
        ).placed.map { item ->
            WidgetCourse(
                day = item.day,
                startNode = item.startNode,
                endNode = item.endNode,
                name = item.name,
                location = item.location,
                teacher = item.teacher,
                weeks = item.weeks,
                colorIndex = item.colorIndex,
                timing = CourseTime.fromPeriods(item.startNode, item.endNode, periods),
            )
        }
        return (portal + custom).sortedWith(
            compareBy({ it.day }, { WidgetRepository.startTime(it) ?: LocalTime.MAX }, { it.startNode }),
        )
    }

    private fun calendar(week: PortalWeek, date: LocalDate) =
        QuickScheduleCalendar.resolve(sharedCalendar, cache?.termSettings.orEmpty(), null, week, date)
}
