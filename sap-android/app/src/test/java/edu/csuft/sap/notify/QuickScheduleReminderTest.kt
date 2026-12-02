package edu.csuft.sap.notify

import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.PORTAL_ZONE
import edu.csuft.sap.data.schedule.Periods
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickTermSettings
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickScheduleReminderTest {
    private val owner = "sap-1"
    private val studentA = PortalSession("student-a", "token-a")
    private val studentB = PortalSession("student-b", "token-b")
    private val sunday = Instant.parse("2026-12-06T07:00:00Z")
    private val currentWeek = PortalWeek(LocalDate.parse("2026-11-30"))
    private val nextWeek = PortalWeek(LocalDate.parse("2026-12-07"))
    private val saved = mutableMapOf<String, String>()
    private val store = QuickScheduleStore(
        read = saved::get,
        write = { owner, data -> saved[owner] = data },
        isRevoked = { false },
        setRevoked = { _, _ -> },
    )

    @Test
    fun sundayPlansMondayOnlyAfterThatStudentsNextWeekIsCached() {
        store.saveSession(store.beginLogin(owner), studentA)
        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), currentWeek, listOf(course("2026-12-06", "周日选修", "19:05")), sunday)
        assertEquals(listOf("周日选修"), plan().map { it.name })

        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), nextWeek, listOf(course("2026-12-07", "周一早课", "08:10")), sunday)
        val monday = plan().last()
        assertEquals("周一早课", monday.name)
        assertEquals("08:10", monday.startText)
        assertEquals(Instant.parse("2026-12-06T23:55:00Z").toEpochMilli(), monday.triggerAtMillis)

        store.saveSession(store.beginLogin(owner), studentB)
        assertEquals(emptyList<ScheduledReminder>(), plan())
        store.saveWeek(owner, requireNotNull(store.session(owner, studentB.identity)), nextWeek, listOf(course("2026-12-07", "学生 B 的课", "08:00")), sunday)
        assertEquals(listOf("学生 B 的课"), plan().map { it.name })

        store.selectIdentity(owner, studentA.identity)
        assertEquals(listOf("周日选修", "周一早课"), plan().map { it.name })
    }

    @Test
    fun changesToPortalAndCustomCoursesUseTheStudentsPeriodTimes() {
        val changed = course("2026-12-06", "原课名", "08:00", "1-2")
        val hidden = course("2026-12-07", "隐藏课程", "10:00")
        store.saveSession(store.beginLogin(owner), studentA)
        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), currentWeek, listOf(changed), sunday)
        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), nextWeek, listOf(hidden), sunday)
        store.hideCourse(owner, nextWeek, hidden)
        store.saveOverride(
            owner, currentWeek, changed,
            PortalCourseEdit("编辑后课程", location = "新教室", day = 7, startNode = 5, endNode = 6),
        )
        store.saveTermSettings(owner, "2026-2027-1", QuickTermSettings("2026-08-31"))
        store.upsertCustomCourse(
            owner, CustomCourse(
                id = "custom", name = "自建课程", teacher = "", location = "", day = 1,
                startNode = 1, endNode = 2, weeks = listOf(15),
            ),
        )
        store.savePeriodTimes(owner, studentA.identity, Periods.DEFAULT.map {
            when (it.node) {
                1 -> it.copy(start = "08:25")
                5 -> it.copy(start = "15:30")
                else -> it
            }
        })

        val planned = plan(lead = 20)
        assertEquals(listOf("编辑后课程", "自建课程"), planned.map { it.name })
        assertEquals(listOf("15:30", "08:25"), planned.map { it.startText })
        assertEquals("新教室", planned.first().location)
        assertEquals(Instant.parse("2026-12-06T07:10:00Z").toEpochMilli(), planned.first().triggerAtMillis)

        store.deleteCustomCourse(owner, "custom")
        store.restoreCourse(owner, nextWeek, hidden)
        assertEquals(listOf("编辑后课程", "隐藏课程"), plan().map { it.name })
    }

    @Test
    fun renamingAPortalCourseKeepsTheExplicitTimesOnUnchangedNodes() {
        val course = course("2026-12-06", "原课名", "19:10", "9-10")
        store.saveSession(store.beginLogin(owner), studentA)
        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), currentWeek, listOf(course), sunday)
        store.saveOverride(
            owner, currentWeek, course,
            PortalCourseEdit("改名", day = 7, startNode = 9, endNode = 10),
        )

        assertEquals("19:10", plan().single().startText)
        assertEquals(Instant.parse("2026-12-06T10:55:00Z").toEpochMilli(), plan().single().triggerAtMillis)
    }

    @Test
    fun midweekSemesterStartIncludesCustomCoursesLaterThatWeek() {
        store.saveSession(store.beginLogin(owner), studentA)
        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), currentWeek, emptyList(), sunday)
        store.saveTermSettings(owner, "2026-2027-1", QuickTermSettings("2026-12-02"))
        store.upsertCustomCourse(
            owner, CustomCourse(
                id = "custom", name = "第一周选修", teacher = "", location = "", day = 7,
                startNode = 9, endNode = 10, weeks = listOf(1),
            ),
        )

        assertEquals("第一周选修", plan().single().name)
    }

    @Test
    fun queuedReminderIsInvalidatedByEditingButSurvivesAnUnchangedRefresh() {
        val course = course("2026-12-06", "周日选修", "19:05")
        store.saveSession(store.beginLogin(owner), studentA)
        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), currentWeek, listOf(course), sunday)
        val scheduled = requireNotNull(makePlan(lead = 15))

        store.saveWeek(owner, requireNotNull(store.session(owner, studentA.identity)), currentWeek, listOf(course), sunday.plusSeconds(10))
        assertTrue(store.matchesReminderSchedule(owner, scheduled.identity, scheduled.revision))

        store.hideCourse(owner, currentWeek, course)
        assertFalse(store.matchesReminderSchedule(owner, scheduled.identity, scheduled.revision))
        assertTrue(plan().isEmpty())
    }

    private fun plan(lead: Int = 15) = makePlan(lead)?.reminders.orEmpty()

    private fun makePlan(lead: Int) = planQuickScheduleReminders(
        store = store,
        owner = owner,
        now = sunday.atZone(PORTAL_ZONE),
        leadMinutes = lead,
        sharedCalendar = emptyMap(),
        fallbackPeriods = Periods.DEFAULT,
    )

    private fun course(date: String, name: String, start: String, sections: String = "") =
        PortalCourse(date, name, "", "教学楼", start, "20:40", sections)
}
