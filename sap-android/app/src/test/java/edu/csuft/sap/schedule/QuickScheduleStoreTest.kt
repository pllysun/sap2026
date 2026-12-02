package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickScheduleStoreTest {
    private val saved = mutableMapOf<String, String>()
    private val revoked = mutableSetOf<String>()
    private fun open(write: (String, String) -> Unit = { owner, data -> saved[owner] = data }) = QuickScheduleStore(
        saved::get, write, revoked::contains,
        { owner, blocked -> if (blocked) revoked.add(owner) else revoked.remove(owner) },
    )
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

    @Test fun aSuccessfulEmptyWeekOnlyClearsThatWeekAndUpdatesItsSuccessTime() {
        val store = open()
        val session = PortalSession("student", "fixture-token")
        val nextWeek = PortalWeek(week.monday.plusWeeks(1))
        val otherCourse = course.copy(date = "2026-12-08", name = "数据结构")
        store.saveSession("sap", session)
        store.saveWeek("sap", session, week, listOf(course), updated)
        store.saveWeek("sap", session, nextWeek, listOf(otherCourse), updated.plusSeconds(60))
        val clearedAt = updated.plusSeconds(120)

        val cleared = store.saveWeek("sap", session, nextWeek, emptyList(), clearedAt)

        assertEquals(PortalWeekSnapshot(emptyList(), clearedAt.toEpochMilli()), cleared)
        assertEquals(PortalWeekSnapshot(listOf(course), updated.toEpochMilli()), open().snapshot("sap", week))
        assertEquals(PortalWeekSnapshot(emptyList(), clearedAt.toEpochMilli()), open().snapshot("sap", nextWeek))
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

    @Test fun aFailedTokenRemovalCannotRestoreASignedOutPortalSession() {
        val session = PortalSession("student", "fixture-token")
        open().saveSession("sap", session)
        open().saveWeek("sap", session, week, listOf(course), updated)

        runCatching { open { _, _ -> error("simulated write failure") }.clearTokens("sap") }

        assertNull(open().session("sap"))
        assertEquals(listOf(course), open().snapshot("sap", week)?.courses)
    }

    @Test fun manualSemesterSettingsArePersistedAndIsolatedPerSapAccountAndPortalIdentity() {
        val store = open()
        val student1 = PortalSession("student-1", "token-1")
        val student2 = PortalSession("student-2", "token-2")
        store.saveSession("sap-a", student1)
        store.saveSession("sap-b", PortalSession("student-1", "other-sap-token"))

        val custom = QuickTermSettings(manualStartDate = "2026-09-07", totalWeeks = 18)
        store.saveTermSettings("sap-a", "2026-2027-1", custom)

        val reopened = open()
        assertEquals(mapOf("2026-2027-1" to custom), reopened.termSettings("sap-a"))
        assertEquals(emptyMap<String, QuickTermSettings>(), reopened.termSettings("sap-b"))

        // 切换到同一 SAP 账号下的另一门户身份，不应看到原身份的设置
        reopened.saveSession("sap-a", student2)
        assertEquals(emptyMap<String, QuickTermSettings>(), reopened.termSettings("sap-a"))

        // 令牌清除/失效后重新登录原身份，设置仍然保留
        reopened.clearTokens("sap-a")
        reopened.saveSession("sap-a", PortalSession("student-1", "token-1-new"))
        assertEquals(mapOf("2026-2027-1" to custom), open().termSettings("sap-a"))
    }

    @Test fun overridesStaySeparateFromPortalBaseAcrossRefreshAndRestore() {
        val store = open()
        val session = PortalSession("student-1", "token-1")
        val otherCourse = course.copy(name = "操作系统", startTime = "10:00", endTime = "11:40", sections = "3-4")
        store.saveSession("sap-a", session)
        store.saveWeek("sap-a", session, week, listOf(course, otherCourse), updated)

        val edit = PortalCourseEdit(
            name = "数据库（已改）",
            teacher = "陈老师",
            location = "自习室",
            day = 2,
            startNode = 1,
            endNode = 2,
        )
        store.saveOverride("sap-a", week, course, edit)
        store.hideCourse("sap-a", week, otherCourse)

        // Portal refresh only updates base snapshot (classroom changed); overrides stay intact.
        val refreshedCourse = course.copy(location = "明理楼202")
        val refreshedOther = otherCourse.copy(location = "明理楼303")
        store.saveWeek("sap-a", session, week, listOf(refreshedCourse, refreshedOther), updated.plusSeconds(60))

        val reopened = open()
        assertEquals(listOf(refreshedCourse, refreshedOther), reopened.snapshot("sap-a", week)?.courses)
        val resolved = resolvePortalWeek(reopened.snapshot("sap-a", week)!!.courses, reopened.overrides("sap-a", week))
        assertEquals(1, resolved.visible.size)
        assertEquals("数据库（已改）", resolved.visible.single().override?.edit?.name)
        assertEquals("明理楼202", resolved.visible.single().base.location)
        assertEquals(1, resolved.hidden.size)
        assertEquals("明理楼303", resolved.hidden.single().base.location)

        // Restoring removes the local override and reveals the latest portal base.
        reopened.restoreCourse("sap-a", week, refreshedCourse)
        reopened.restoreCourse("sap-a", week, refreshedOther)
        assertEquals(emptyList<PortalCourseOverride>(), open().overrides("sap-a", week))
        val afterRestore = resolvePortalWeek(open().snapshot("sap-a", week)!!.courses, open().overrides("sap-a", week))
        assertEquals(2, afterRestore.visible.size)
        assertEquals("明理楼202", afterRestore.visible.first().base.location)
    }

    @Test fun overridesAreIsolatedPerAccountAndPortalIdentityAndWorkWhenSessionExpired() {
        val store = open()
        val session1 = PortalSession("student-1", "t1")
        val session2 = PortalSession("student-2", "t2")
        store.saveSession("sap-a", session1)
        store.saveWeek("sap-a", session1, week, listOf(course), updated)
        store.expireSession("sap-a", session1)

        // Even after portal session expires, offline hide/restore still works on cached week.
        store.hideCourse("sap-a", week, course)
        assertEquals(1, open().overrides("sap-a", week).size)

        // Switching to another portal identity or another SAP account sees no leaked overrides.
        store.saveSession("sap-a", session2)
        store.saveWeek("sap-a", session2, week, listOf(course), updated)
        assertEquals(emptyList<PortalCourseOverride>(), open().overrides("sap-a", week))

        store.saveSession("sap-b", PortalSession("student-1", "tb"))
        store.saveWeek("sap-b", PortalSession("student-1", "tb"), week, listOf(course), updated)
        assertEquals(emptyList<PortalCourseOverride>(), open().overrides("sap-b", week))

        // Switching back to student-1 restores its overrides.
        store.saveSession("sap-a", PortalSession("student-1", "t1-new"))
        assertEquals(1, open().overrides("sap-a", week).size)
    }
}
