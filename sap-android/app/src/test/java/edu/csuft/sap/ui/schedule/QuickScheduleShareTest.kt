package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickPortal
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.data.schedule.signInQuickSchedule
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickScheduleShareTest {
    private val saved = mutableMapOf<String, String>()
    private val store = QuickScheduleStore(
        saved::get, { owner, data -> saved[owner] = data },
        isRevoked = { false }, setRevoked = { _, _ -> },
    )
    private val session = PortalSession("student-1", "fixture-token")
    private val now = Instant.parse("2026-12-01T02:00:00Z")
    private val thisWeek = PortalWeek(LocalDate.of(2026, 11, 30))
    private val nextWeek = PortalWeek(LocalDate.of(2026, 12, 7))
    private val thisWeekCourse = PortalCourse("2026-12-01", "数据库", "陈老师", "明理楼101", "08:00", "09:40", "1-2")
    private val unslottedCourse = PortalCourse("2026-12-02", "实验课", "林老师", "实验楼201", "12:30", "13:30", "")
    private val nextWeekCourse = PortalCourse("2026-12-08", "数据结构", "王老师", "笃行楼302", "19:00", "20:40", "11-12")

    @Test
    fun sharesCurrentlyDisplayedWeekDatesAndCourses() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        store.saveWeek("sap", requestSession, thisWeek, listOf(thisWeekCourse, unslottedCourse), now)
        val weeks = offlineWeeks(backgroundScope)

        weeks.onForeground("sap")
        runCurrent()

        val content = quickScheduleShareContent(weeks.state.value)
        assertNotNull(content)
        content!!
        assertEquals("快速课表", content.title)
        assertEquals("2026-11-30 至 2026-12-06", content.subtitle)
        assertEquals("2026-11-30", content.fileKey)
        assertEquals((1..7).toList(), content.days)
        assertEquals((0L..6L).map(thisWeek.monday::plusDays), content.weekDates)
        assertEquals(10, content.periodCount)
        assertEquals(1, content.courses.size)
        val displayed = content.courses.single()
        assertEquals("数据库", displayed.name)
        assertEquals("陈老师", displayed.teacher)
        assertEquals("明理楼101", displayed.location)
        assertEquals(2, displayed.day)
        assertEquals(1, displayed.startNode)
        assertEquals(2, displayed.endNode)
        assertEquals(listOf("2026-12-02 · 12:30–13:30 · 实验课"), content.notes)
    }

    @Test
    fun sharesSelectedCachedWeekAfterFlippingWeeks() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        store.saveWeek("sap", requestSession, thisWeek, listOf(thisWeekCourse), now)
        store.saveWeek("sap", requestSession, nextWeek, listOf(nextWeekCourse), now)
        val weeks = offlineWeeks(backgroundScope)

        weeks.onForeground("sap")
        runCurrent()
        assertEquals(listOf("数据库"), quickScheduleShareContent(weeks.state.value)!!.courses.map { it.name })

        weeks.show("sap", nextWeek)
        runCurrent()
        val nextContent = quickScheduleShareContent(weeks.state.value)!!
        assertEquals("2026-12-07 至 2026-12-13", nextContent.subtitle)
        assertEquals("2026-12-07", nextContent.fileKey)
        assertEquals((0L..6L).map(nextWeek.monday::plusDays), nextContent.weekDates)
        assertEquals(12, nextContent.periodCount)
        assertEquals(listOf("数据结构"), nextContent.courses.map { it.name })
        assertEquals(2, nextContent.courses.single().day)
        assertEquals(11, nextContent.courses.single().startNode)
        assertEquals(12, nextContent.courses.single().endNode)

        weeks.show("sap", thisWeek)
        runCurrent()
        val backContent = quickScheduleShareContent(weeks.state.value)!!
        assertEquals("2026-11-30", backContent.fileKey)
        assertEquals(10, backContent.periodCount)
        assertEquals(listOf("数据库"), backContent.courses.map { it.name })
    }

    @Test
    fun sharesEmptySyncedWeekWithBrowsedWeekDates() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        store.saveWeek("sap", requestSession, nextWeek, emptyList(), now)
        val weeks = offlineWeeks(backgroundScope)

        weeks.show("sap", nextWeek)
        runCurrent()

        val content = quickScheduleShareContent(weeks.state.value)!!
        assertEquals("2026-12-07 至 2026-12-13", content.subtitle)
        assertEquals((0L..6L).map(nextWeek.monday::plusDays), content.weekDates)
        assertTrue(content.courses.isEmpty())
        assertTrue(content.notes.isEmpty())
    }

    @Test
    fun doesNotBuildShareContentForUnsyncedWeek() = runTest {
        signInQuickSchedule(store, "sap", session)
        val weeks = offlineWeeks(backgroundScope)

        weeks.show("sap", nextWeek)
        runCurrent()

        assertNull(quickScheduleShareContent(weeks.state.value))
    }

    @Test
    fun sharesVisibleOverridesCustomCoursesAndTheStudentsPeriodTimes() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        val hidden = thisWeekCourse.copy(name = "隐藏课程", sections = "5-6")
        store.saveWeek("sap", requestSession, thisWeek, listOf(thisWeekCourse, hidden), now)
        val weeks = offlineWeeks(backgroundScope)
        weeks.onForeground("sap")
        weeks.editCourse(
            "sap", thisWeekCourse, PortalCourseEdit("实际显示的名称", "陈老师", "自习室", 2, 1, 2),
        )
        weeks.hideCourse("sap", hidden)
        weeks.upsertCustomCourse(
            "sap", CustomCourse(id = "self", name = "自建课", day = 3, startNode = 3, endNode = 4, weeks = listOf(1)),
        )
        weeks.savePeriodTimes("sap", session.identity, Periods.FULL_TEMPLATE.map {
            if (it.node == 1) it.copy(start = "08:25") else it
        })

        val content = requireNotNull(quickScheduleShareContent(weeks.state.value))
        assertEquals(listOf("实际显示的名称", "自建课"), content.courses.map { it.name })
        assertEquals("自习室", content.courses.first().location)
        assertEquals("08:25", content.courses.first().effectiveTiming().start.toString())
        assertEquals("08:25", content.periods.first().start)
    }

    private fun offlineWeeks(scope: kotlinx.coroutines.CoroutineScope) = QuickScheduleWeeks(
        store = store,
        portal = QuickPortal { _, _ -> emptyList() },
        scope = scope,
        now = { now },
        isOnline = { false },
    )
}
