package edu.csuft.sap.data.schedule

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScheduleCopyTest {
    private val start = LocalDate.of(2026, 9, 7)
    private val calendar = QuickCalendarDisplay(
        selectedTerm = "2026-2027-1",
        termLabel = "2026-2027 第1学期",
        startDate = start,
        totalWeeks = 20,
    )

    @Test fun partialTermPreservesOnlyCachedWeeksIncludingSuccessfulEmptyWeeks() {
        val copy = buildQuickScheduleCopy(
            calendar = calendar,
            displayedWeek = week(3),
            anchorWeek = week(3),
            snapshots = mapOf(
                week(4).monday.toString() to snapshot(course(4, "数据库")),
                week(1).monday.toString() to snapshot(course(1, "数据库")),
                week(2).monday.toString() to snapshot(),
                week(0).monday.toString() to snapshot(course(0, "上学期课")),
                week(21).monday.toString() to snapshot(course(21, "下学期课")),
            ),
            overridesByWeek = emptyMap(),
            customCourses = emptyList(),
        )!!

        assertEquals("2026-2027 第1学期 副本", copy.name)
        assertEquals("覆盖 1-2、4周（共 3 周）", copy.coverageLabel)
        assertEquals(listOf(1, 2, 4), copy.weeks.map { it.teachingWeek })
        assertEquals(listOf(1, 0, 1), copy.weeks.map { it.courses.size })
        assertEquals("2026-09-28 至 2026-10-04", copy.weeks.last().dateRange)
    }

    @Test fun savesEditedAndCustomCoursesAndOmitsHiddenCourses() {
        val edited = course(1, "数据库")
        val hidden = course(1, "操作系统")
        val seminar = course(1, "新生讲座").copy(startTime = "19:30", endTime = "21:00", sections = "")
        val repeated = course(2, "数据库")
        val custom = CustomCourse(
            id = "custom-1", name = "算法讨论", day = 5, startNode = 7, endNode = 8,
            weeks = listOf(1, 2, 5), customColor = 0xFF123456,
        )
        val copy = buildQuickScheduleCopy(
            calendar = calendar,
            displayedWeek = week(1),
            anchorWeek = week(1),
            snapshots = mapOf(
                week(1).monday.toString() to snapshot(edited, hidden, seminar),
                week(2).monday.toString() to snapshot(repeated),
            ),
            overridesByWeek = mapOf(
                week(1).monday.toString() to listOf(
                    PortalCourseOverride(
                        "edit", edited, edit = PortalCourseEdit(
                            name = "数据库实验", teacher = "陈老师", location = "机房302",
                            day = 3, startNode = 5, endNode = 6, colorIndex = 4, customColor = 0xFF224466,
                        ),
                    ),
                    PortalCourseOverride("hide", hidden, hidden = true),
                ),
            ),
            customCourses = listOf(custom, custom.copy(id = "outside", name = "未缓存周自建课", weeks = listOf(5))),
        )!!

        val first = copy.weeks[0].courses
        val second = copy.weeks[1].courses
        assertEquals(listOf("数据库实验", "新生讲座", "算法讨论"), first.map { it.course.name })
        assertEquals(listOf("数据库", "算法讨论"), second.map { it.course.name })
        assertEquals("明理楼101", second[0].course.location)
        assertEquals("08:10–09:40", second[0].portalTime)
        assertEquals("机房302", first[0].course.location)
        assertEquals(listOf(3, 5, 6), listOf(first[0].course.day, first[0].course.startNode, first[0].course.endNode))
        assertEquals(0xFF224466L, first[0].course.customColor)
        assertEquals(CourseTime.fromPeriods(5, 6).label(), first[0].portalTime)
        assertEquals(0, first[1].course.startNode)
        assertEquals("19:30–21:00", first[1].portalTime)
        assertEquals(custom.customColor, first[2].course.customColor)
        assertTrue(first[2].course.id != second[1].course.id)
    }

    @Test fun dateOnlyFallbackUsesTheDisplayedWeekAndTheLiveCustomWeekAnchor() {
        val custom = CustomCourse(id = "c", name = "自建课", day = 2, startNode = 1, endNode = 2, weeks = listOf(2))
        val snapshots = mapOf(
            week(1).monday.toString() to snapshot(course(1, "其他周")),
            week(2).monday.toString() to snapshot(),
        )
        val copy = buildQuickScheduleCopy(
            QuickCalendarDisplay(), week(2), week(1), snapshots, emptyMap(), listOf(custom),
        )!!
        assertEquals("覆盖 2026-09-14 至 2026-09-20（共 1 周）", copy.coverageLabel)
        assertNull(copy.weeks.single().teachingWeek)
        assertEquals("自建课", copy.weeks.single().courses.single().course.name)
        assertNull(buildQuickScheduleCopy(QuickCalendarDisplay(), week(3), week(1), snapshots, emptyMap(), listOf(custom)))
    }

    @Test fun excludesWeeksFromNextKnownTermEvenWhenManualTotalWeeksOverlap() {
        val resolved = QuickScheduleCalendar.resolve(
            sharedCalendar = mapOf("2026-2027-1" to start.toString(), "2026-2027-2" to week(21).monday.toString()),
            personalSettings = mapOf("2026-2027-1" to QuickTermSettings(totalWeeks = 30)),
            selectedTerm = "2026-2027-1",
            week = week(20),
            today = week(20).monday,
        )
        val snapshots = mapOf(
            week(20).monday.toString() to snapshot(course(20, "本学期课")),
            week(21).monday.toString() to snapshot(course(21, "下学期课")),
        )
        val copy = buildQuickScheduleCopy(resolved, week(20), week(20), snapshots, emptyMap(), emptyList())!!
        assertEquals(20, copy.weeks.single().teachingWeek)
        assertEquals("本学期课", copy.weeks.single().courses.single().course.name)
    }

    private fun week(number: Int) = PortalWeek(start.plusWeeks((number - 1).toLong()))

    private fun course(number: Int, name: String) =
        PortalCourse(week(number).monday.plusDays(1).toString(), name, "陈老师", "明理楼101", "08:10", "09:40", "1-2")

    private fun snapshot(vararg courses: PortalCourse) = PortalWeekSnapshot(courses.toList(), 1000L)
}
