package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test fun marksTheChangedOccurrenceUntilTheNextSuccessfulRefresh() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val original = course.copy(eventId = "same-class")
        val moved = original.copy(date = "2026-12-02", location = "明理楼202", startTime = "10:00", endTime = "11:40", sections = "3-4")
        val added = original.copy(eventId = "new-class", date = "2026-12-03")

        val first = requireNotNull(store.saveWeek("sap", session, week, listOf(original), updated))
        assertTrue(first.changedCourseIndices.orEmpty().isEmpty())
        val changed = requireNotNull(store.saveWeek("sap", session, week, listOf(added, moved), updated.plusSeconds(30)))
        assertEquals(setOf(1), changed.changedCourseIndices)
        assertEquals(changed, open().snapshot("sap", week))

        val sameAgain = requireNotNull(store.saveWeek("sap", session, week, listOf(moved, added), updated.plusSeconds(60)))
        assertTrue(sameAgain.changedCourseIndices.orEmpty().isEmpty())
        assertEquals(sameAgain, open().snapshot("sap", week))
    }

    @Test fun onlyMarksRoomChangesWithAnUnambiguousOccurrenceWhenEventIdsAreUnavailable() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val other = course.copy(location = "明理楼102")
        val moved = course.copy(location = "明理楼202")

        store.saveWeek("sap", session, week, listOf(course, other), updated)
        val ambiguous = store.saveWeek("sap", session, week, listOf(moved, other), updated.plusSeconds(30))
        assertTrue(requireNotNull(ambiguous).changedCourseIndices.orEmpty().isEmpty())

        store.saveWeek("sap", session, week, listOf(course), updated.plusSeconds(60))
        val unambiguous = store.saveWeek("sap", session, week, listOf(moved), updated.plusSeconds(90))
        assertEquals(setOf(0), unambiguous?.changedCourseIndices)
    }

    @Test fun comparesSchoolClockAndSectionValuesWithoutTreatingTheirSpellingAsAChange() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val previous = course.copy(eventId = "stable-id")
        val reformatted = previous.copy(startTime = "8:00:00", endTime = "09:40:00", sections = "第1～2节")

        store.saveWeek("sap", session, week, listOf(previous), updated)
        val sameTime = store.saveWeek("sap", session, week, listOf(reformatted), updated.plusSeconds(30))
        assertTrue(requireNotNull(sameTime).changedCourseIndices.orEmpty().isEmpty())

        val changedTime = store.saveWeek(
            "sap", session, week, listOf(reformatted.copy(startTime = "08:10")), updated.plusSeconds(60),
        )
        assertEquals(setOf(0), changedTime?.changedCourseIndices)
    }

    @Test fun doesNotMarkAReplacementWithADifferentExplicitEventId() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val previous = course.copy(eventId = "old-id")
        val replacement = previous.copy(eventId = "different-id", location = "明理楼202")

        store.saveWeek("sap", session, week, listOf(previous), updated)
        val newWeek = store.saveWeek("sap", session, week, listOf(replacement), updated.plusSeconds(30))
        assertTrue(requireNotNull(newWeek).changedCourseIndices.orEmpty().isEmpty())
        assertEquals(listOf(replacement), newWeek.courses)
    }

    @Test fun aReusedIdAloneDoesNotIdentifyAnUnrelatedNewCourse() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val original = course.copy(eventId = "calendar-id")
        val unrelated = original.copy(
            date = "2026-12-04",
            name = "算法课",
            teacher = "另一位老师",
            location = "明理楼202",
            sections = "5-6",
        )

        store.saveWeek("sap", session, week, listOf(original), updated)
        val refreshed = store.saveWeek("sap", session, week, listOf(unrelated), updated.plusSeconds(60))
        assertTrue(requireNotNull(refreshed).changedCourseIndices.orEmpty().isEmpty())
    }

    @Test fun aReusedIdAndTitleDoNotIdentifyAnotherOccurrenceWithoutCorroboratingDetails() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val original = course.copy(eventId = "calendar-id")
        val replacement = original.copy(
            date = "2026-12-04",
            teacher = "另一位老师",
            location = "明理楼202",
            startTime = "14:00",
            endTime = "15:40",
            sections = "5-6",
        )

        store.saveWeek("sap", session, week, listOf(original), updated)
        val refreshed = requireNotNull(store.saveWeek("sap", session, week, listOf(replacement), updated.plusSeconds(60)))
        assertEquals(listOf(replacement), refreshed.courses)
        assertTrue(refreshed.changedCourseIndices.orEmpty().isEmpty())
    }

    @Test fun marksAChangedTitleWhenTheOccurrenceSlotAndTeacherStillMatch() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val original = course.copy(eventId = "calendar-id")
        val renamed = original.copy(name = "数据库系统")

        store.saveWeek("sap", session, week, listOf(original), updated)
        val refreshed = store.saveWeek("sap", session, week, listOf(renamed), updated.plusSeconds(60))
        assertEquals(setOf(0), refreshed?.changedCourseIndices)
    }

    @Test fun aUniqueIdMatchDoesNotMakeTheRemainingSlotMatchAmbiguous() {
        val store = open()
        store.saveSession(store.beginLogin("sap"), PortalSession("student", "fixture-token"))
        val session = requireNotNull(store.session("sap"))
        val identified = course.copy(eventId = "reliable-id", location = "明理楼102")
        val moved = course.copy(location = "明理楼202")

        store.saveWeek("sap", session, week, listOf(identified, course), updated)
        val refreshed = store.saveWeek("sap", session, week, listOf(moved, identified), updated.plusSeconds(60))
        assertEquals(setOf(0), refreshed?.changedCourseIndices)
    }

    @Test fun reopensTheSavedWeekOnlyForTheSameSapAccountAndPortalIdentity() {
        val store = open()
        val firstSession = PortalSession("student-1", "first-token")
        store.saveSession(store.beginLogin("sap-a"), firstSession)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", firstSession.identity)), week, listOf(course), updated)
        store.saveSession(store.beginLogin("sap-b"), PortalSession("student-1", "other-sap-token"))

        val reopened = open()
        assertEquals("first-token", reopened.session("sap-a")?.token)
        assertEquals(PortalWeekSnapshot(listOf(course), updated.toEpochMilli()), reopened.snapshot("sap-a", week))
        assertNull(reopened.snapshot("sap-a", PortalWeek(week.monday.plusWeeks(1))))
        assertNull(reopened.snapshot("sap-b", week))

        reopened.saveSession(reopened.beginLogin("sap-a"), PortalSession("student-2", "other-identity-token"))
        assertNull(reopened.snapshot("sap-a", week))
        reopened.saveSession(reopened.beginLogin("sap-a"), PortalSession("student-1", "new-first-token"))
        assertEquals(listOf(course), reopened.snapshot("sap-a", week)?.courses)
    }

    @Test fun aSuccessfulEmptyWeekOnlyClearsThatWeekAndUpdatesItsSuccessTime() {
        val store = open()
        val session = PortalSession("student", "fixture-token")
        val nextWeek = PortalWeek(week.monday.plusWeeks(1))
        val otherCourse = course.copy(date = "2026-12-08", name = "数据结构")
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), week, listOf(course), updated)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), nextWeek, listOf(otherCourse), updated.plusSeconds(60))
        val clearedAt = updated.plusSeconds(120)

        val cleared = store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), nextWeek, emptyList(), clearedAt)

        assertEquals(PortalWeekSnapshot(emptyList(), clearedAt.toEpochMilli()), cleared)
        assertEquals(PortalWeekSnapshot(listOf(course), updated.toEpochMilli()), open().snapshot("sap", week))
        assertEquals(PortalWeekSnapshot(emptyList(), clearedAt.toEpochMilli()), open().snapshot("sap", nextWeek))
    }

    @Test fun anUpdateAfterLogoutCannotOverwriteTheStoredWeek() {
        val store = open()
        val session = PortalSession("student", "fixture-token")
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), week, listOf(course), updated)
        val requestSession = requireNotNull(store.session("sap"))
        store.clearTokens("sap")

        assertNull(store.session("sap"))
        assertNull(store.saveWeek("sap", requestSession, week, emptyList(), updated.plusSeconds(300)))
        assertEquals(PortalWeekSnapshot(listOf(course), updated.toEpochMilli()), open().snapshot("sap", week))
    }

    @Test fun aFailedTokenRemovalCannotRestoreASignedOutPortalSession() {
        val session = PortalSession("student", "fixture-token")
        open().saveSession(open().beginLogin("sap"), session)
        open().saveWeek("sap", requireNotNull(open().session("sap", session.identity)), week, listOf(course), updated)

        runCatching { open { _, _ -> error("simulated write failure") }.clearTokens("sap") }

        assertNull(open().session("sap"))
        assertEquals(listOf(course), open().snapshot("sap", week)?.courses)
    }

    @Test fun manualSemesterSettingsArePersistedAndIsolatedPerSapAccountAndPortalIdentity() {
        val store = open()
        val student1 = PortalSession("student-1", "token-1")
        val student2 = PortalSession("student-2", "token-2")
        store.saveSession(store.beginLogin("sap-a"), student1)
        store.saveSession(store.beginLogin("sap-b"), PortalSession("student-1", "other-sap-token"))

        val custom = QuickTermSettings(manualStartDate = "2026-09-07", totalWeeks = 18)
        store.saveTermSettings("sap-a", "2026-2027-1", custom)

        val reopened = open()
        assertEquals(mapOf("2026-2027-1" to custom), reopened.termSettings("sap-a"))
        assertEquals(emptyMap<String, QuickTermSettings>(), reopened.termSettings("sap-b"))

        // 切换到同一 SAP 账号下的另一门户身份，不应看到原身份的设置
        reopened.saveSession(reopened.beginLogin("sap-a"), student2)
        assertEquals(emptyMap<String, QuickTermSettings>(), reopened.termSettings("sap-a"))

        // 令牌清除/失效后重新登录原身份，设置仍然保留
        reopened.clearTokens("sap-a")
        reopened.saveSession(reopened.beginLogin("sap-a"), PortalSession("student-1", "token-1-new"))
        assertEquals(mapOf("2026-2027-1" to custom), open().termSettings("sap-a"))
    }

    @Test fun overridesStaySeparateFromPortalBaseAcrossRefreshAndRestore() {
        val store = open()
        val session = PortalSession("student-1", "token-1")
        val otherCourse = course.copy(name = "操作系统", startTime = "10:00", endTime = "11:40", sections = "3-4")
        store.saveSession(store.beginLogin("sap-a"), session)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", session.identity)), week, listOf(course, otherCourse), updated)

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
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", session.identity)), week, listOf(refreshedCourse, refreshedOther), updated.plusSeconds(60))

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
        store.saveSession(store.beginLogin("sap-a"), session1)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", session1.identity)), week, listOf(course), updated)
        store.expireSession("sap-a", requireNotNull(store.session("sap-a", session1.identity)))

        // Even after portal session expires, offline hide/restore still works on cached week.
        store.hideCourse("sap-a", week, course)
        assertEquals(1, open().overrides("sap-a", week).size)

        // Switching to another portal identity or another SAP account sees no leaked overrides.
        store.saveSession(store.beginLogin("sap-a"), session2)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", session2.identity)), week, listOf(course), updated)
        assertEquals(emptyList<PortalCourseOverride>(), open().overrides("sap-a", week))

        store.saveSession(store.beginLogin("sap-b"), PortalSession("student-1", "tb"))
        store.saveWeek("sap-b", requireNotNull(store.session("sap-b", "student-1")), week, listOf(course), updated)
        assertEquals(emptyList<PortalCourseOverride>(), open().overrides("sap-b", week))

        // Switching back to student-1 restores its overrides.
        store.saveSession(store.beginLogin("sap-a"), PortalSession("student-1", "t1-new"))
        assertEquals(1, open().overrides("sap-a", week).size)
    }

    @Test fun customCoursesAreIsolatedPerAccountAndIdentityAndSurviveEmptyPortalRefresh() {
        val store = open()
        val firstSession = PortalSession("student-1", "first-token")
        store.saveSession(store.beginLogin("sap-a"), firstSession)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", firstSession.identity)), week, listOf(course), updated)
        store.saveSession(store.beginLogin("sap-b"), PortalSession("student-1", "other-sap-token"))

        val added = CustomCourse(
            id = "custom-1", name = "算法讨论", teacher = "林老师", location = "求是楼203",
            day = 3, startNode = 3, endNode = 4, weeks = listOf(1, 2, 13, 14), colorIndex = 2,
        )
        assertEquals(listOf(added), store.upsertCustomCourse("sap-a", added))

        val reopened = open()
        assertEquals(listOf(added), reopened.customCourses("sap-a"))
        assertEquals(emptyList<CustomCourse>(), reopened.customCourses("sap-b"))

        reopened.saveSession(reopened.beginLogin("sap-a"), PortalSession("student-2", "student-2-token"))
        assertEquals(emptyList<CustomCourse>(), reopened.customCourses("sap-a"))

        val reloadedFirst = PortalSession("student-1", "refreshed-token")
        reopened.saveSession(reopened.beginLogin("sap-a"), reloadedFirst)
        assertEquals(listOf(added), reopened.customCourses("sap-a"))

        val edited = added.copy(name = "算法进阶", location = "求是楼305", weeks = listOf(13, 14))
        assertEquals(listOf(edited), reopened.upsertCustomCourse("sap-a", edited))

        reopened.saveWeek("sap-a", requireNotNull(reopened.session("sap-a", reloadedFirst.identity)), week, emptyList(), updated.plusSeconds(600))
        assertEquals(emptyList<PortalCourse>(), open().snapshot("sap-a", week)?.courses)
        assertEquals(listOf(edited), open().customCourses("sap-a"))

        assertEquals(emptyList<CustomCourse>(), open().deleteCustomCourse("sap-a", added.id))
        assertEquals(emptyList<CustomCourse>(), open().customCourses("sap-a"))
        assertEquals(updated.plusSeconds(600).toEpochMilli(), open().snapshot("sap-a", week)?.updatedAtMillis)
    }

    @Test fun customCoursesRemainReadableAndEditableAfterSessionExpiresOrLogout() {
        val store = open()
        val session = PortalSession("student-1", "fixture-token")
        store.saveSession(store.beginLogin("sap"), session)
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
        assertEquals(emptyList<QuickScheduleCopy>(), store.copies("sap", "student-1"))
        val added = CustomCourse(id = "c1", name = "补课", day = 1, startNode = 1, endNode = 2, weeks = listOf(1))
        assertEquals(listOf(added), store.upsertCustomCourse("sap", added))
    }

    @Test fun savedCopiesAreIsolatedEditableAndNeverRewrittenByPortalRefresh() {
        val store = open()
        val owner = "sap-a"
        val session = PortalSession("student-1", "token-1")
        store.saveSession(store.beginLogin(owner), session)
        store.saveWeek(owner, requireNotNull(store.session(owner, session.identity)), week, listOf(course), updated)
        val draft = store.prepareCopy(owner, session.identity, QuickCalendarDisplay(), week, week)!!
        val monday = week.monday.toString()
        val original = draft.weeks.single().courses.single().course

        // A refresh while the confirmation dialog is open does not change its preview.
        val refreshed = course.copy(location = "明理楼999")
        store.saveWeek(owner, requireNotNull(store.session(owner, session.identity)), week, listOf(refreshed), updated.plusSeconds(60))
        assertEquals(listOf(draft), store.saveCopy(owner, session.identity, draft))
        assertEquals(listOf(draft), open().copies(owner, session.identity))

        val edited = original.copy(location = "自习室")
        assertNull(store.updateCopyCourse(owner, session.identity, draft.id, "2026-12-07", edited.id, edited))
        open().updateCopyCourse(owner, session.identity, draft.id, monday, edited.id, edited)
        val extra = CustomCourse(id = "x", name = "补课", day = 5, startNode = 3, endNode = 4)
        open().updateCopyCourse(owner, session.identity, draft.id, monday, extra.id, extra)
        val saved = open().copies(owner, session.identity).single()
        assertEquals(listOf(edited, extra), saved.weeks.single().courses.map { it.course })
        assertEquals("08:00–09:40", saved.weeks.single().courses.first().portalTime)
        open().updateCopyCourse(owner, session.identity, draft.id, monday, extra.id, null)
        assertEquals(listOf(edited), open().copies(owner, session.identity).single().weeks.single().courses.map { it.course })
        assertEquals(listOf(refreshed), open().snapshot(owner, week)?.courses)

        open().saveSession(open().beginLogin("sap-b"), PortalSession(session.identity, "different-owner"))
        assertEquals(emptyList<QuickScheduleCopy>(), open().copies("sap-b", session.identity))
        open().saveSession(open().beginLogin(owner), PortalSession("student-2", "token-2"))
        assertEquals(emptyList<QuickScheduleCopy>(), open().copies(owner, "student-2"))
        assertEquals(emptyList<QuickScheduleCopy>(), open().copies(owner, session.identity))
        assertNull(open().saveCopy(owner, session.identity, draft.copy(id = "stale")))
        assertNull(open().updateCopyCourse(owner, session.identity, draft.id, monday, edited.id, null))
        open().saveSession(open().beginLogin(owner), PortalSession(session.identity, "token-1b"))
        assertEquals(1, open().copies(owner, session.identity).size)

        open().clearTokens(owner)
        assertNull(open().session(owner))
        assertEquals(1, open().copies(owner, session.identity).size)
    }

    @Test fun removedIdentityCannotBeRecreatedByLateWorkEvenIfAReaddReturnsTheSameToken() {
        val store = open()
        val portal = PortalSession("student", "fixture-token")
        val oldSession = signInQuickSchedule(store, "sap", portal)
        val oldLogin = store.beginLogin("sap")
        val secondWeek = PortalWeek(week.monday.plusWeeks(1))
        store.saveWeek("sap", oldSession, week, listOf(course), updated)
        store.saveWeek("sap", oldSession, secondWeek, emptyList(), updated)
        store.saveSettings("sap", portal.identity, defaultQuickScheduleSettings.copy(hideTeacher = true))

        assertTrue(store.removeIdentity("sap", portal.identity))
        assertNull(open().selectedIdentity("sap"))
        assertNull(open().snapshot("sap", week, portal.identity))
        assertNull(open().snapshot("sap", secondWeek, portal.identity))
        assertFalse(store.saveSession(oldLogin, portal))
        assertNull(store.saveWeek("sap", oldSession, week, listOf(course), updated))

        val newSession = signInQuickSchedule(store, "sap", portal)
        assertNull(store.saveWeek("sap", oldSession, week, listOf(course), updated))
        assertFalse(store.expireSession("sap", oldSession))
        assertNull(open().settings("sap", portal.identity))
        assertEquals(newSession.revision, open().session("sap")?.revision)
    }

}

internal fun signInQuickSchedule(store: QuickScheduleStore, owner: String, portal: PortalSession): PortalSession {
    check(store.saveSession(store.beginLogin(owner), portal))
    return requireNotNull(store.session(owner, portal.identity))
}
