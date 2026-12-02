package edu.csuft.sap.notify

import edu.csuft.sap.data.schedule.CourseTime
import edu.csuft.sap.data.schedule.Period
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleCalendar
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.data.schedule.courseTime
import edu.csuft.sap.data.schedule.dateIn
import edu.csuft.sap.data.schedule.resolvePortalWeek
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters

internal data class ReminderCourse(val name: String, val location: String, val time: CourseTime)

internal data class ScheduledReminder(
    val name: String,
    val location: String,
    val startText: String,
    val endText: String,
    val startMillis: Long,
    val triggerAtMillis: Long,
    val leadMinutes: Int,
)

internal data class QuickScheduleReminderPlan(
    val identity: String,
    val revision: Long,
    val reminders: List<ScheduledReminder>,
)

internal fun planQuickScheduleReminders(
    store: QuickScheduleStore,
    owner: String,
    now: ZonedDateTime,
    leadMinutes: Int,
    sharedCalendar: Map<String, String>,
    fallbackPeriods: List<Period>,
): QuickScheduleReminderPlan? {
    val schedule = store.cachedSchedule(owner) ?: return null
    val periods = schedule.periodTimes ?: fallbackPeriods
    val today = now.toLocalDate()
    val reminders = planReminders(now, leadMinutes) { date ->
        val week = PortalWeek(date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)))
        val snapshot = schedule.weeks[week.monday.toString()] ?: return@planReminders emptyList()
        val overrides = schedule.overrides[week.monday.toString()].orEmpty()
        val portal = resolvePortalWeek(snapshot.courses, overrides).visible
            .filter { it.dateIn(week) == date }
            .map {
                val edit = it.override?.edit
                ReminderCourse(edit?.name ?: it.base.name, edit?.location ?: it.base.location, it.courseTime(periods))
            }
        val calendar = QuickScheduleCalendar.resolve(
            sharedCalendar, schedule.termSettings, selectedTerm = null, week = week, today = date,
        )
        val custom = QuickScheduleWeekCourses.build(
            week = week,
            portalCourses = emptyList(),
            customCourses = schedule.customCourses,
            semesterStartDate = calendar.startDate?.toString(),
            totalWeeks = calendar.totalWeeks,
            anchorWeek = PortalWeek(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))),
        ).placed.filter { it.isThisWeek && it.day == date.dayOfWeek.value }
            .map { ReminderCourse(it.name, it.location, it.effectiveTiming(periods)) }
        (portal + custom).sortedBy { it.time.start }
    }
    return QuickScheduleReminderPlan(schedule.identity, schedule.reminderRevision, reminders)
}

internal fun planReminders(
    now: ZonedDateTime,
    leadMinutes: Int,
    coursesOn: (LocalDate) -> List<ReminderCourse>,
): List<ScheduledReminder> = buildList {
    // 提前排好明天的课，避免次日重排闹钟因系统休眠延迟而漏掉早课。
    for (dayOffset in 0L..1L) {
        val date = now.toLocalDate().plusDays(dayOffset)
        for (course in coursesOn(date)) {
            val start = course.time.start ?: continue
            val startAt = date.atTime(start).atZone(now.zone)
            val triggerAt = startAt.minusMinutes(leadMinutes.toLong())
            if (triggerAt.isBefore(now)) continue
            add(
                ScheduledReminder(
                    name = course.name,
                    location = course.location,
                    startText = start.toString().take(5),
                    endText = course.time.end?.toString()?.take(5).orEmpty(),
                    startMillis = startAt.toInstant().toEpochMilli(),
                    triggerAtMillis = triggerAt.toInstant().toEpochMilli(),
                    leadMinutes = leadMinutes,
                ),
            )
        }
    }
}
