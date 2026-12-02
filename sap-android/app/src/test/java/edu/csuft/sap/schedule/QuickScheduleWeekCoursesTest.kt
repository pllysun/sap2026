package edu.csuft.sap.data.schedule

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScheduleWeekCoursesTest {
    private val week13 = PortalWeek(LocalDate.of(2026, 11, 30))
    private val week14 = PortalWeek(LocalDate.of(2026, 12, 7))
    private val semesterStart = "2026-09-07" // 2026-11-30 is Monday of week 13

    private val portalCourse = PortalCourse(
        date = "2026-12-01", name = "数据库", teacher = "陈老师", location = "明理楼101",
        startTime = "08:00", endTime = "09:40", sections = "1-2",
    )

    @Test fun mergesPortalAndCustomCoursesAndRespectsApplicableWeeksAcrossFlippedWeeks() {
        val onlyWeek13 = CustomCourse(
            id = "c-13", name = "竞赛培训", teacher = "林老师", location = "求是楼203",
            day = 3, startNode = 3, endNode = 4, weeks = listOf(13), colorIndex = 2,
        )
        val bothWeeks = CustomCourse(
            id = "c-both", name = "英语角", teacher = "", location = "图书馆",
            day = 5, startNode = 7, endNode = 8, weeks = listOf(13, 14), colorIndex = 4,
        )

        val display13 = QuickScheduleWeekCourses.build(
            week = week13,
            portalCourses = listOf(portalCourse),
            customCourses = listOf(onlyWeek13, bothWeeks),
            semesterStartDate = semesterStart,
        )
        assertEquals(13, display13.teachingWeek)
        assertEquals(13, display13.editorWeek)
        assertEquals(listOf("数据库", "竞赛培训", "英语角"), display13.placed.map { it.name })
        assertTrue(display13.placed.first { it.name == "竞赛培训" }.isCustom)
        assertFalse(display13.placed.first { it.name == "数据库" }.isCustom)

        val display14 = QuickScheduleWeekCourses.build(
            week = week14,
            portalCourses = emptyList(),
            customCourses = listOf(onlyWeek13, bothWeeks),
            semesterStartDate = semesterStart,
        )
        assertEquals(14, display14.teachingWeek)
        assertEquals(listOf("英语角"), display14.placed.map { it.name })
    }

    @Test fun showsCustomCoursesWhenPortalWeekIsEmptyOrUnsyncedAndWithoutCalendar() {
        val allWeeks = CustomCourse(
            id = "c-all", name = "晚自习", day = 2, startNode = 9, endNode = 10,
            weeks = (1..20).toList(), colorIndex = 1,
        )
        val display = QuickScheduleWeekCourses.build(
            week = week14,
            portalCourses = emptyList(),
            customCourses = listOf(allWeeks),
            semesterStartDate = null,
        )
        assertNull(display.teachingWeek)
        assertEquals(1, display.editorWeek)
        assertEquals(1, display.placed.size)
        assertEquals("晚自习", display.placed.single().name)
        assertEquals("c-all", display.placed.single().customId)
        assertTrue(display.placed.single().isThisWeek)
    }

    @Test fun slotDetailsIncludesOverlappingPortalAndCustomCourses() {
        val customSameSlot = CustomCourse(
            id = "c-overlap", name = "数据库习题课", day = 2, startNode = 1, endNode = 2,
            weeks = listOf(13), colorIndex = 3,
        )
        val customOtherWeek = CustomCourse(
            id = "c-other", name = "下周专题", day = 2, startNode = 1, endNode = 2,
            weeks = listOf(14), colorIndex = 5,
        )
        val display = QuickScheduleWeekCourses.build(
            week = week13,
            portalCourses = listOf(portalCourse), // 2026-12-01 is Tuesday (day = 2), nodes 1-2
            customCourses = listOf(customSameSlot, customOtherWeek),
            semesterStartDate = semesterStart,
        )
        val clicked = display.placed.first { it.name == "数据库" }
        val details = QuickScheduleWeekCourses.slotCourses(
            display = display,
            customCourses = listOf(customSameSlot, customOtherWeek),
            clicked = clicked,
            showOtherWeekInDetail = true,
        )
        assertEquals(listOf("数据库", "数据库习题课", "下周专题"), details.map { it.name })
        assertTrue(details[0].isThisWeek)
        assertTrue(details[1].isThisWeek)
        assertFalse(details[2].isThisWeek)
    }

    @Test fun resolvesMatchingSemesterStartDateAndDoesNotLeakWeekOneCourseOntoVacationWeeks() {
        val calendar = mapOf(
            "2025-2026-2" to "2026-03-02",
            "2026-2027-1" to "2026-09-07",
        )
        assertEquals("2026-09-07", QuickScheduleWeekCourses.resolveSemesterStartDate(calendar, week13))
        val vacationWeek = PortalWeek(LocalDate.of(2026, 8, 10))
        val vacationStart = QuickScheduleWeekCourses.resolveSemesterStartDate(calendar, vacationWeek)
        val weekOneOnly = CustomCourse(
            id = "c-w1", name = "开学第一课", day = 1, startNode = 1, endNode = 2, weeks = listOf(1),
        )
        val vacationDisplay = QuickScheduleWeekCourses.build(
            week = vacationWeek,
            portalCourses = emptyList(),
            customCourses = listOf(weekOneOnly),
            semesterStartDate = vacationStart,
        )
        assertNull(vacationDisplay.teachingWeek)
        assertEquals(emptyList<String>(), vacationDisplay.placed.map { it.name })
    }

    @Test fun withoutCalendarUsesAnchorWeekSoNonWeekOneCoursesStillMatchFlippedWeeks() {
        val evenWeekCourse = CustomCourse(
            id = "c-even", name = "双周讨论", day = 2, startNode = 3, endNode = 4, weeks = listOf(2, 4),
        )
        val firstWeekDisplay = QuickScheduleWeekCourses.build(
            week = week13,
            portalCourses = emptyList(),
            customCourses = listOf(evenWeekCourse),
            semesterStartDate = null,
            anchorWeek = week13,
        )
        assertEquals(emptyList<String>(), firstWeekDisplay.placed.map { it.name })

        val nextWeekDisplay = QuickScheduleWeekCourses.build(
            week = week14,
            portalCourses = emptyList(),
            customCourses = listOf(evenWeekCourse),
            semesterStartDate = null,
            anchorWeek = week13,
        )
        assertEquals(listOf("双周讨论"), nextWeekDisplay.placed.map { it.name })
    }
}
