package edu.csuft.sap.widget

import edu.csuft.sap.data.schedule.CourseTime
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickTermSettings
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickWidgetScheduleTest {
    private val monday = LocalDate.parse("2026-09-14")
    private val week = PortalWeek.onDate(monday)
    private val sunday = week.sunday
    private val now = Instant.parse("2026-09-20T16:00:00Z")
    private val owner = "sap-a"
    private val alice = PortalSession("student-a", "fixture-token-a")
    private val bob = PortalSession("student-b", "fixture-token-b")
    private val stored = mutableMapOf<String, String>()
    private val revoked = mutableMapOf<String, Boolean>()
    private val changes = mutableListOf<String>()

    private fun store() = QuickScheduleStore(
        read = { stored[it] },
        write = { key, value -> stored[key] = value },
        isRevoked = { revoked[it] == true },
        setRevoked = { key, value -> revoked[key] = value },
        onScheduleChanged = { changes += it },
    )

    @Test
    fun visibleCoursesUsePersistedEditsCustomCoursesAndStudentTimes() {
        val store = store()
        val math = course(monday, "高等数学", "math")
        val hidden = course(monday, "已隐藏课程", "hidden")
        val moved = course(monday, "调时课程", "moved")
        val event = course(monday.plusDays(1), "讲座", "event").copy(
            sections = "", startTime = "12:15", endTime = "12:40",
        )
        store.saveSession(store.beginLogin(owner), alice)
        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week, listOf(math, hidden, moved, event), now)
        store.saveOverride(owner, week, math, PortalCourseEdit("高等数学（改）", day = 1, startNode = 1, endNode = 2))
        store.hideCourse(owner, week, hidden)
        store.saveOverride(owner, week, moved, PortalCourseEdit("已移到周三", day = 3, startNode = 3, endNode = 4))
        store.upsertCustomCourse(owner, CustomCourse(
            id = "club", name = "社团例会", day = 1, startNode = 5, endNode = 6, weeks = listOf(2),
        ))
        store.saveTermSettings(owner, "2026-2027-1", QuickTermSettings("2026-09-09", 18))
        store.savePeriodTimes(owner, alice.identity, Periods.DEFAULT.map {
            if (it.node == 1) it.copy(start = "08:15") else it
        })
        // A location change from the portal still matches the same occurrence.
        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week, listOf(math.copy(location = "新课室"), hidden, moved, event), now)

        val data = widgetData()
        val today = scheduleWidgetState(data, ScheduleWidgetMode.TODAY, monday)
        assertEquals("今日 9/14 · 第2周", today.title)
        assertEquals(listOf("高等数学（改）", "社团例会"), today.courses.map { it.name })
        assertEquals(CourseTime(LocalTime.of(8, 15), LocalTime.of(9, 45)), today.courses[0].timing)
        assertEquals(CourseTime(LocalTime.of(14, 0), LocalTime.of(15, 40)), today.courses[1].timing)

        val thisWeek = scheduleWidgetState(data, ScheduleWidgetMode.WEEK, monday)
        assertEquals(listOf("高等数学（改）", "社团例会", "讲座", "已移到周三"), thisWeek.courses.map { it.name })
        assertEquals(3, thisWeek.courses.last().day)
        assertEquals(LocalTime.of(10, 0), WidgetRepository.startTime(thisWeek.courses.last()))
        val unslotted = thisWeek.courses.single { it.name == "讲座" }
        assertEquals("12:15-12:40", WidgetRepository.timeRangeLabel(unslotted))
        assertEquals(0, widgetPeriodCount(listOf(unslotted)))
    }

    @Test
    fun sundayPreviewDistinguishesMissingEmptyAndPopulatedMondayCache() {
        val store = store()
        store.saveSession(store.beginLogin(owner), alice)
        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week, emptyList(), now)
        val nextMonday = week.next().monday
        assertEquals(nextMonday, WidgetRepository.dateTime(widgetData(), now).toLocalDate())

        fun preview() = scheduleWidgetState(widgetData(), ScheduleWidgetMode.TOMORROW, sunday)
        val missing = preview()
        assertEquals(nextMonday, missing.date)
        assertEquals("周一 9/21 · 第3周", missing.title)
        assertEquals("尚未同步，请打开 App 更新", missing.emptyText)

        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week.next(), emptyList(), now)
        val empty = preview()
        assertEquals("周一无课", empty.emptyText)
        assertTrue(empty.courses.isEmpty())

        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week.next(), listOf(course(nextMonday, "下周课程", "next")), now)
        assertEquals(listOf("下周课程"), preview().courses.map { it.name })
    }

    @Test
    fun changingStudentsReadsOnlySelectedCachedScheduleWithoutRequiringPortalToken() {
        val store = store()
        store.saveSession(store.beginLogin(owner), alice)
        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week, listOf(course(monday, "学生 A 的课", "a")), now)
        store.saveSession(store.beginLogin(owner), bob)
        store.saveSession(store.beginLogin("sap-b"), alice)
        store.saveWeek("sap-b", requireNotNull(store.session("sap-b", alice.identity)), week, listOf(course(monday, "其他 SAP 账号的课", "other")), now)
        changes.clear()

        fun names() = scheduleWidgetState(widgetData(), ScheduleWidgetMode.TODAY, monday).courses.map { it.name }
        assertTrue(names().isEmpty())
        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week, listOf(course(monday, "更新后的 A 的课", "a")), now)
        assertTrue(changes.isEmpty())
        store.saveWeek(owner, requireNotNull(store.session(owner, bob.identity)), week, listOf(course(monday, "学生 B 的课", "b")), now)
        assertEquals(listOf(owner), changes)
        assertEquals(listOf("学生 B 的课"), names())

        assertTrue(store.selectIdentity(owner, alice.identity))
        assertEquals(listOf(owner, owner), changes)
        assertEquals(listOf("更新后的 A 的课"), names())
        store.expireSession(owner, requireNotNull(store.session(owner, alice.identity)))
        assertNull(store.session(owner))
        assertNotNull(store.cachedSchedule(owner))
        assertEquals(listOf("更新后的 A 的课"), names())
    }

    @Test
    fun showsActualDatesWithoutCalendarAndKeepsDifferentTimesForSameCourseName() {
        val store = store()
        store.saveSession(store.beginLogin(owner), alice)
        val early = course(monday, "讲座", "1").copy(startTime = "12:15", endTime = "12:40", sections = "")
        val late = early.copy(startTime = "13:15", endTime = "13:40", eventId = "2")
        store.saveWeek(owner, requireNotNull(store.session(owner, alice.identity)), week, listOf(late, early), now)
        val today = scheduleWidgetState(widgetData(emptyMap()), ScheduleWidgetMode.TODAY, monday)

        assertEquals("今日 9/14 · 未设周次", today.title)
        assertEquals(listOf("12:15", "13:15"), today.courses.map(WidgetRepository::startTimeLabel))
        assertEquals(late.startTime, WidgetRepository.startTimeLabel(
            requireNotNull(WidgetRepository.nextClass(today.courses, LocalTime.of(13, 0))),
        ))
    }

    private fun widgetData(shared: Map<String, String> = mapOf("2026-2027-1" to "2026-09-07")) =
        WidgetData(
            bound = true,
            profileName = "快速课表",
            currentWeek = null,
            courses = emptyList(),
            quickSchedule = QuickWidgetSchedule(store().cachedSchedule(owner), shared, Periods.DEFAULT),
        )

    private fun course(date: LocalDate, name: String, eventId: String) =
        PortalCourse(date.toString(), name, "教师", "教室", "08:05", "09:45", "1-2", eventId)
}
