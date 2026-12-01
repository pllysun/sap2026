package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickScheduleStoreTest {
    private val saved = mutableMapOf<String, String>()
    private fun open() = QuickScheduleStore(saved::get) { owner, data -> saved[owner] = data }
    private val week = PortalWeek(LocalDate.of(2026, 11, 30))
    private val updated = Instant.parse("2026-12-01T02:30:00Z")
    private val course = PortalCourse("2026-12-01", "数据库", "陈老师", "明理楼101", "08:00", "09:40", "1-2")

    @Test fun reopensTheSavedWeekOnlyForTheSameSapAccountAndPortalIdentity() {
        val store = open()
        val firstSession = PortalSession("student-1", "first-token")
        store.saveSession("sap-a", firstSession)
        store.saveWeek("sap-a", firstSession, week, listOf(course), updated)
        store.saveSession("sap-b", PortalSession("student-1", "other-sap-token"))

        val reopened = open()
        assertEquals("first-token", reopened.session("sap-a")?.token)
        assertEquals(PortalWeekSnapshot(listOf(course), updated.toEpochMilli()), reopened.snapshot("sap-a", week))
        assertNull(reopened.snapshot("sap-a", PortalWeek(week.monday.plusWeeks(1))))
        assertNull(reopened.snapshot("sap-b", week))

        reopened.saveSession("sap-a", PortalSession("student-2", "other-identity-token"))
        assertNull(reopened.snapshot("sap-a", week))
        reopened.saveSession("sap-a", PortalSession("student-1", "new-first-token"))
        assertEquals(listOf(course), reopened.snapshot("sap-a", week)?.courses)
    }

    @Test fun anUpdateAfterLogoutCannotOverwriteTheStoredWeek() {
        val store = open()
        val session = PortalSession("student", "fixture-token")
        store.saveSession("sap", session)
        store.saveWeek("sap", session, week, listOf(course), updated)
        store.clearTokens("sap")

        assertNull(store.session("sap"))
        assertNull(store.saveWeek("sap", session, week, emptyList(), updated.plusSeconds(300)))
        assertEquals(PortalWeekSnapshot(listOf(course), updated.toEpochMilli()), open().snapshot("sap", week))
    }

    @Test fun appearancePersistsAcrossReopenAndStaysWithTheSameSapAccountAndPortalIdentity() {
        val store = open()
        store.saveSession("sap-a", PortalSession("student-1", "first-token"))
        store.saveSession("sap-a", PortalSession("student-2", "second-token"))
        store.saveSession("sap-b", PortalSession("student-1", "other-account-token"))
        val appearance = ScheduleSettings(showWeekend = false, hideTeacher = true, rowHeight = 72)
        store.saveSettings("sap-a", "student-1", appearance)
        val periods = Periods.DEFAULT.map { if (it.node == 1) it.copy(start = "08:10") else it }
        store.savePeriodTimes("sap-a", "student-1", periods)

        val reopened = open()
        reopened.saveSession("sap-a", PortalSession("student-1", "new-first-token"))
        assertEquals(appearance, reopened.settings("sap-a", "student-1"))
        assertEquals(defaultQuickScheduleSettings, reopened.settings("sap-a", "student-2"))
        assertEquals(defaultQuickScheduleSettings, reopened.settings("sap-b", "student-1"))
        assertEquals(periods, reopened.periodTimes("sap-a", "student-1"))
        assertNull(reopened.periodTimes("sap-a", "student-2"))
        assertNull(reopened.periodTimes("sap-b", "student-1"))
    }
}
