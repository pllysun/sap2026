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

    @Test fun customCoursesAreIsolatedPerAccountAndIdentityAndSurviveEmptyPortalRefresh() {
        val store = open()
        val firstSession = PortalSession("student-1", "first-token")
        store.saveSession("sap-a", firstSession)
        store.saveWeek("sap-a", firstSession, week, listOf(course), updated)
        store.saveSession("sap-b", PortalSession("student-1", "other-sap-token"))

        val added = CustomCourse(
            id = "custom-1", name = "算法讨论", teacher = "林老师", location = "求是楼203",
            day = 3, startNode = 3, endNode = 4, weeks = listOf(1, 2, 13, 14), colorIndex = 2,
        )
        assertEquals(listOf(added), store.upsertCustomCourse("sap-a", added))

        val reopened = open()
        assertEquals(listOf(added), reopened.customCourses("sap-a"))
        assertEquals(emptyList<CustomCourse>(), reopened.customCourses("sap-b"))

        reopened.saveSession("sap-a", PortalSession("student-2", "student-2-token"))
        assertEquals(emptyList<CustomCourse>(), reopened.customCourses("sap-a"))

        val reloadedFirst = PortalSession("student-1", "refreshed-token")
        reopened.saveSession("sap-a", reloadedFirst)
        assertEquals(listOf(added), reopened.customCourses("sap-a"))

        val edited = added.copy(name = "算法进阶", location = "求是楼305", weeks = listOf(13, 14))
        assertEquals(listOf(edited), reopened.upsertCustomCourse("sap-a", edited))

        reopened.saveWeek("sap-a", reloadedFirst, week, emptyList(), updated.plusSeconds(600))
        assertEquals(emptyList<PortalCourse>(), open().snapshot("sap-a", week)?.courses)
        assertEquals(listOf(edited), open().customCourses("sap-a"))

        assertEquals(emptyList<CustomCourse>(), open().deleteCustomCourse("sap-a", added.id))
        assertEquals(emptyList<CustomCourse>(), open().customCourses("sap-a"))
        assertEquals(updated.plusSeconds(600).toEpochMilli(), open().snapshot("sap-a", week)?.updatedAtMillis)
    }

    @Test fun customCoursesRemainReadableAndEditableAfterSessionExpiresOrLogout() {
        val store = open()
        val session = PortalSession("student-1", "fixture-token")
        store.saveSession("sap", session)
        val first = CustomCourse(id = "c1", name = "自习", day = 2, startNode = 5, endNode = 6, weeks = listOf(13))
        store.upsertCustomCourse("sap", first)
        store.clearTokens("sap")

        assertNull(open().session("sap"))
        assertEquals(listOf(first), open().customCourses("sap"))

        val second = CustomCourse(id = "c2", name = "社团例会", day = 5, startNode = 9, endNode = 10, weeks = listOf(13, 14))
        assertEquals(listOf(first, second), open().upsertCustomCourse("sap", second))
        assertNull(open().session("sap"))
        assertEquals(listOf(second), open().deleteCustomCourse("sap", "c1"))
    }

    @Test fun legacyStoreJsonWithoutCustomCoursesFieldReadsSafely() {
        saved["sap"] = """{"selectedIdentity":"student-1","identities":{"student-1":{"token":"t","weeks":{}}}}"""
        val store = open()
        assertEquals(emptyList<CustomCourse>(), store.customCourses("sap"))
        val added = CustomCourse(id = "c1", name = "补课", day = 1, startNode = 1, endNode = 2, weeks = listOf(1))
        assertEquals(listOf(added), store.upsertCustomCourse("sap", added))
    }
}
