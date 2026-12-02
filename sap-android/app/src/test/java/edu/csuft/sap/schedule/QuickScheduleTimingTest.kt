package edu.csuft.sap.schedule

import edu.csuft.sap.data.schedule.DisplayCourse
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.resolveTiming
import edu.csuft.sap.ui.schedule.secondLine
import edu.csuft.sap.widget.WidgetCourse
import edu.csuft.sap.widget.WidgetRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalTime

class QuickScheduleTimingTest {
    @Test fun customBoundaryWinsAndOtherBoundaryUsesPortalTime() {
        val periods = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:12") else it }
        val course = PortalCourse("2026-12-01", "数据结构", "", "", "08:05:00", "09:35:00", "1-2节")

        val timing = course.resolveTiming(periods)

        assertEquals(1..2, timing.nodes)
        assertEquals(LocalTime.of(8, 12), timing.time.start)
        assertEquals(LocalTime.of(9, 35), timing.time.end)
    }

    @Test fun unchangedRowsUsePortalTimesAndSectionOnlyCoursesUseTheFullPeriodTable() {
        val course = PortalCourse("2026-12-01", "数据结构", "", "", "8:05:00", "09:35:00", "1-2节")

        assertEquals("08:05–09:35", course.resolveTiming(Periods.DEFAULT).time.label())
        val late = course.copy(startTime = "", endTime = "", sections = "第11～12节").resolveTiming(Periods.DEFAULT)
        assertEquals(11..12, late.nodes)
        assertEquals("20:50–22:30", late.time.label())
    }

    @Test fun unmatchedPortalTimesRemainAvailableToTheWidgetAndReminderTimeAccessors() {
        val course = PortalCourse("2026-12-01", "临时课程", "", "", "12:20:00", "12:45:00", "")
        val periods = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:12") else it }
        val timing = course.resolveTiming(periods)
        val widgetCourse = WidgetCourse(2, 0, 0, course.name, "", "", emptyList(), 0, timing = timing.time)

        assertNull(timing.nodes)
        assertEquals("12:20–12:45", timing.time.label())
        assertEquals(LocalTime.of(12, 20), WidgetRepository.startTime(widgetCourse))
        assertEquals(LocalTime.of(12, 45), WidgetRepository.endTime(widgetCourse))
    }

    @Test fun aMissingPortalBoundaryDoesNotBecomeAnInventedTimeForConsumers() {
        val course = PortalCourse("2026-12-01", "临时课程", "", "", "12:20", "", "")
        val timing = course.resolveTiming(Periods.DEFAULT)
        val widgetCourse = WidgetCourse(2, 0, 1, course.name, "", "", emptyList(), 0, timing = timing.time)

        assertEquals("12:20", timing.time.label())
        assertNull(WidgetRepository.endTime(widgetCourse))
    }

    @Test fun acceptsPeriodNumbersFromOlderCachedCourses() {
        val course = PortalCourse("2026-12-01", "数据库", "", "", "3", "4", "")
        assertEquals("10:00–11:40", course.resolveTiming(Periods.DEFAULT).time.label())
    }

    @Test fun aRegularPortalClockTimeCanIdentifyACustomizedPeriod() {
        val periods = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:12", end = "08:50") else it }
        val course = PortalCourse("2026-12-01", "数据结构", "", "", "08:00:00", "08:45:00", "")
        val timing = course.resolveTiming(periods)

        assertEquals(1..1, timing.nodes)
        assertEquals("08:12–08:50", timing.time.label())
    }

    @Test fun customizingOnlyOneBoundaryOfAPeriodDoesNotOverrideTheOtherBoundaryPortalTime() {
        val endOnlyCustomized = Periods.DEFAULT.map { if (it.node == 1) it.copy(end = "08:50") else it }
        val twoPeriod = PortalCourse("2026-12-01", "数据结构", "", "", "08:05:00", "09:35:00", "1-2节")
            .resolveTiming(endOnlyCustomized)
        assertEquals(1..2, twoPeriod.nodes)
        assertEquals(LocalTime.of(8, 5), twoPeriod.time.start)
        assertEquals(LocalTime.of(9, 35), twoPeriod.time.end)

        val startOnlyCustomized = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:12") else it }
        val singlePeriod = PortalCourse("2026-12-01", "数据结构", "", "", "08:05:00", "08:40:00", "1-1节")
            .resolveTiming(startOnlyCustomized)
        assertEquals(1..1, singlePeriod.nodes)
        assertEquals(LocalTime.of(8, 12), singlePeriod.time.start)
        assertEquals(LocalTime.of(8, 40), singlePeriod.time.end)
    }

    @Test fun partialClockTimeMatchWithoutSectionsDoesNotApplyPeriodCustomization() {
        val periods = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:12", end = "08:50") else it }
        val course = PortalCourse("2026-12-01", "临时讲座", "", "", "08:05:00", "08:45:00", "")
        val timing = course.resolveTiming(periods)

        assertNull(timing.nodes)
        assertEquals(LocalTime.of(8, 5), timing.time.start)
        assertEquals(LocalTime.of(8, 45), timing.time.end)
    }

    @Test fun reversedSectionRangeFallsBackToPortalTimes() {
        val periods = Periods.DEFAULT.map { if (it.node == 2) it.copy(end = "09:50") else it }
        val course = PortalCourse("2026-12-01", "异常节次", "", "", "10:05:00", "11:35:00", "4-2节")
        val timing = course.resolveTiming(periods)

        assertNull(timing.nodes)
        assertEquals(LocalTime.of(10, 5), timing.time.start)
        assertEquals(LocalTime.of(11, 35), timing.time.end)
    }

    @Test fun displayDetailAndWidgetFormattersReuseResolvedCourseTime() {
        val periods = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:12") else it }
        val resolved = PortalCourse("2026-12-01", "数据结构", "张老师", "一教101", "08:05:00", "09:35:00", "1-2节")
            .resolveTiming(periods)
        val display = DisplayCourse(
            name = "数据结构",
            teacher = "张老师",
            location = "一教101",
            day = 2,
            startNode = 1,
            endNode = 2,
            weeks = listOf(1),
            colorIndex = 0,
            isCustom = false,
            timing = resolved.time,
        )
        val widgetCourse = WidgetCourse(2, 1, 2, "数据结构", "张老师", "一教101", listOf(1), 0, timing = resolved.time)

        assertEquals(resolved.time, display.effectiveTiming(Periods.DEFAULT))
        assertEquals("1周 ｜ 第1–2节（08:12–09:35）", secondLine(display))
        assertEquals("08:12", WidgetRepository.startTimeLabel(widgetCourse))
        assertEquals("08:12-09:35", WidgetRepository.timeRangeLabel(widgetCourse))
    }
}
