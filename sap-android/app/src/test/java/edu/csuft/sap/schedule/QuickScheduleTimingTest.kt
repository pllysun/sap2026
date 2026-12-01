package edu.csuft.sap.schedule

import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.resolveTiming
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
}
