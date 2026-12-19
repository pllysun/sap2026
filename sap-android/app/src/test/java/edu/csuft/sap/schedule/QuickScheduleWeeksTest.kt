package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickScheduleWeeksTest {
    private val saved = mutableMapOf<String, String>()
    private val revoked = mutableSetOf<String>()
    private val store = QuickScheduleStore(
        read = saved::get,
        write = { owner, data -> saved[owner] = data },
        isRevoked = revoked::contains,
        setRevoked = { owner, blocked -> if (blocked) revoked.add(owner) else revoked.remove(owner) },
    )
    private val session = PortalSession("student-1", "fixture-token")
    private val now = Instant.parse("2026-12-01T02:00:00Z")
    private val thisWeek = PortalWeek(LocalDate.of(2026, 11, 30))
    private val nextWeek = PortalWeek(LocalDate.of(2026, 12, 7))
    private val course = PortalCourse("2026-12-01", "数据库", "陈老师", "明理楼101", "08:00", "09:40", "1-2")

    @Test fun switchingWeeksRequestsTheTargetWeekAndKeepsLateResponsesInTheirOwnWeek() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), thisWeek, listOf(course), Instant.parse("2026-11-30T01:00:00Z"))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.onForeground("sap")
        runCurrent()
        assertEquals(listOf(thisWeek), portal.requests)
        weeks.show("sap", nextWeek)
        runCurrent()
        assertEquals(listOf(thisWeek, nextWeek), portal.requests)
        assertEquals(nextWeek, weeks.state.value.week)
        assertNull(weeks.state.value.snapshot)

        val nextCourse = course.copy(date = "2026-12-08", name = "数据结构")
        portal.pending[1].complete(listOf(nextCourse))
        runCurrent()
        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(listOf(nextCourse), weeks.state.value.snapshot?.courses)

        val refreshedCourse = course.copy(name = "数据库原理")
        portal.pending[0].complete(listOf(refreshedCourse))
        runCurrent()
        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(listOf(nextCourse), weeks.state.value.snapshot?.courses)
        assertEquals(listOf(refreshedCourse), store.snapshot("sap", thisWeek)?.courses)

        // 已有缓存的周再次翻到时仍要重新请求，缓存只负责先展示。
        weeks.show("sap", thisWeek)
        runCurrent()
        assertEquals(listOf(thisWeek, nextWeek, thisWeek), portal.requests)
        assertEquals(listOf(refreshedCourse), weeks.state.value.snapshot?.courses)
    }

    @Test fun aValidEmptyWeekClearsOnlyThatWeekAndUpdatesItsSuccessTime() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), thisWeek, listOf(course), Instant.parse("2026-12-01T01:00:00Z"))
        val oldNextCourse = course.copy(date = "2026-12-08")
        val requestSession = requireNotNull(store.session("sap"))
        store.saveWeek("sap", requestSession, nextWeek, listOf(oldNextCourse), now)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.onForeground("sap")
        runCurrent()
        weeks.show("sap", nextWeek)
        runCurrent()
        portal.pending.single().complete(emptyList())
        runCurrent()

        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(emptyList<PortalCourse>(), weeks.state.value.snapshot?.courses)
        assertEquals(now.toEpochMilli(), weeks.state.value.snapshot?.updatedAtMillis)
        assertFalse(weeks.state.value.loading)
        assertEquals(listOf(course), store.snapshot("sap", thisWeek)?.courses)
        assertEquals(Instant.parse("2026-12-01T01:00:00Z").toEpochMilli(),
            store.snapshot("sap", thisWeek)?.updatedAtMillis)
    }

    @Test fun previewReadsTheTargetWeekCacheWithoutSelectingOrRequestingIt() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val cached = course.copy(date = "2026-12-07", name = "离散数学")
        store.saveWeek("sap", requireNotNull(store.session("sap")), nextWeek, listOf(cached), now)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(
            store, portal, backgroundScope, now = { now },
            cachedCalendar = { mapOf("2026-2027-1" to "2026-08-31") },
        )
        weeks.onForeground("sap")
        runCurrent()

        val preview = weeks.previewWeek(weeks.state.value, nextWeek)
        assertEquals(nextWeek, preview.week)
        assertEquals(15, preview.calendar.teachingWeek)
        assertEquals(listOf(cached), preview.snapshot?.courses)
        assertFalse(preview.loading)
        assertEquals(thisWeek, weeks.state.value.week)
        assertEquals(listOf(thisWeek), portal.requests)

        weeks.show("sap", nextWeek)
        runCurrent()
        assertEquals(listOf(thisWeek, nextWeek), portal.requests)
        assertEquals(listOf(cached), weeks.state.value.snapshot?.courses)
        assertTrue(weeks.state.value.loading)
    }

    @Test fun manualRefreshTargetsTheDisplayedWeekAfterAnEarlierSuccessToday() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        var clock = now
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { clock })
        val nextCourse = course.copy(date = "2026-12-08", name = "数据结构")

        weeks.onForeground("sap")
        runCurrent()
        portal.pending.single().complete(listOf(course))
        runCurrent()
        val thisWeekBeforeRefresh = store.snapshot("sap", thisWeek)
        assertEquals(now.toEpochMilli(), thisWeekBeforeRefresh?.updatedAtMillis)

        weeks.show("sap", nextWeek)
        runCurrent()
        portal.pending.last().complete(listOf(nextCourse))
        runCurrent()
        weeks.refreshDisplayedWeek("sap")
        runCurrent()

        assertEquals(listOf(thisWeek, nextWeek, nextWeek), portal.requests)
        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(listOf(nextCourse), weeks.state.value.snapshot?.courses)
        assertTrue(weeks.state.value.loading)

        clock = now.plusSeconds(60)
        val moved = nextCourse.copy(location = "明理楼202")
        portal.pending.last().complete(listOf(moved))
        runCurrent()

        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(PortalWeekSnapshot(listOf(moved), clock.toEpochMilli(), changedCourseIndices = setOf(0)), weeks.state.value.snapshot)
        assertEquals(weeks.state.value.snapshot, store.snapshot("sap", nextWeek))
        assertEquals(thisWeekBeforeRefresh, store.snapshot("sap", thisWeek))
    }

    @Test fun rapidManualRefreshesShareOneRequestUntilItCompletes() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        var clock = now
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { clock })

        weeks.onForeground("sap")
        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        assertEquals(listOf(thisWeek), portal.requests)
        portal.pending.single().complete(listOf(course))
        runCurrent()

        weeks.refreshDisplayedWeek("sap")
        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        assertEquals(listOf(thisWeek, thisWeek), portal.requests)
        assertEquals(PortalWeekSnapshot(listOf(course), now.toEpochMilli()), weeks.state.value.snapshot)
        assertTrue(weeks.state.value.loading)
        clock = now.plusSeconds(60)
        val moved = course.copy(location = "明理楼202")
        portal.pending.last().complete(listOf(moved))
        runCurrent()
        assertEquals(PortalWeekSnapshot(listOf(moved), clock.toEpochMilli(), changedCourseIndices = setOf(0)), weeks.state.value.snapshot)
        assertFalse(weeks.state.value.loading)

        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        assertEquals(listOf(thisWeek, thisWeek, thisWeek), portal.requests)
        clock = now.plusSeconds(120)
        portal.pending.last().complete(emptyList())
        runCurrent()
        assertEquals(PortalWeekSnapshot(emptyList(), clock.toEpochMilli()), store.snapshot("sap", thisWeek))
        assertFalse(weeks.state.value.loading)
    }

    @Test fun aFailedManualRefreshKeepsTheCachedCoursesTheirSuccessTimeAndHighlights() = runTest {
        val cachedAt = Instant.parse("2026-12-01T01:00:00Z")
        store.saveSession(store.beginLogin("sap"), session)
        val nextCourse = course.copy(date = "2026-12-08")
        val moved = nextCourse.copy(location = "明理楼202")
        val activeSession = requireNotNull(store.session("sap", session.identity))
        store.saveWeek("sap", activeSession, nextWeek, listOf(nextCourse), cachedAt.minusSeconds(60))
        store.saveWeek("sap", activeSession, nextWeek, listOf(moved), cachedAt)
        val portal = RecordingPortal()
        var online = false
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now }, isOnline = { online })

        weeks.show("sap", nextWeek)
        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        assertTrue(portal.requests.isEmpty())
        online = true
        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        assertEquals(listOf(nextWeek), portal.requests)
        portal.pending.single().completeExceptionally(java.io.IOException("network down"))
        runCurrent()

        assertEquals(PortalWeekSnapshot(listOf(moved), cachedAt.toEpochMilli(), changedCourseIndices = setOf(0)), weeks.state.value.snapshot)
        assertEquals(weeks.state.value.snapshot, store.snapshot("sap", nextWeek))
        assertEquals("获取该周课表失败，请检查网络后重试", weeks.state.value.error)
        assertFalse(weeks.state.value.loading)
    }

    @Test fun anExpiredPortalSessionKeepsTheCachedWeekAndAsksToLogInAgain() = runTest {
        val cachedAt = Instant.parse("2026-12-01T01:00:00Z")
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), nextWeek, listOf(course), cachedAt)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.show("sap", nextWeek)
        runCurrent()
        portal.pending.single().completeExceptionally(
            PortalRequestException("学校门户登录已失效，请重新登录", sessionExpired = true),
        )
        runCurrent()

        assertEquals(listOf(course), weeks.state.value.snapshot?.courses)
        assertEquals(cachedAt.toEpochMilli(), weeks.state.value.snapshot?.updatedAtMillis)
        assertEquals("学校门户登录已失效，请重新登录", weeks.state.value.error)
        assertTrue(weeks.state.value.needsLogin)
        assertNull(store.session("sap"))
    }

    @Test fun offlineWeeksNeverRequestThePortalAndKeepUnsyncedWeeksEmpty() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), thisWeek, listOf(course), Instant.parse("2026-12-01T01:00:00Z"))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now }, isOnline = { false })

        weeks.onForeground("sap")
        runCurrent()
        assertEquals(emptyList<PortalWeek>(), portal.requests)
        assertEquals(listOf(course), weeks.state.value.snapshot?.courses)
        assertTrue(weeks.state.value.offline)
        assertFalse(weeks.state.value.loading)

        weeks.show("sap", nextWeek)
        runCurrent()
        assertEquals(emptyList<PortalWeek>(), portal.requests)
        assertNull(weeks.state.value.snapshot)
        assertTrue(weeks.state.value.offline)
    }

    @Test fun returningToAWeekReusesItsRequestAndLateResponsesStayInTheirWeek() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), thisWeek, listOf(course), Instant.parse("2026-11-30T01:00:00Z"))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.onForeground("sap")
        runCurrent()
        weeks.show("sap", nextWeek)
        runCurrent()
        weeks.show("sap", thisWeek)
        runCurrent()
        assertEquals(listOf(thisWeek, nextWeek), portal.requests)
        assertEquals(thisWeek, weeks.state.value.week)

        val nextCourse = course.copy(date = "2026-12-08", name = "数据结构")
        portal.pending[1].complete(listOf(nextCourse))
        runCurrent()
        assertEquals(thisWeek, weeks.state.value.week)
        assertEquals(listOf(course), weeks.state.value.snapshot?.courses)
        assertEquals(listOf(nextCourse), store.snapshot("sap", nextWeek)?.courses)

        val refreshedCourse = course.copy(name = "数据库原理")
        portal.pending[0].complete(listOf(refreshedCourse))
        runCurrent()
        assertEquals(thisWeek, weeks.state.value.week)
        assertEquals(listOf(refreshedCourse), weeks.state.value.snapshot?.courses)
    }

    @Test fun aLateResponseForAnotherAccountOnlyUpdatesThatAccountsCache() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        var currentOwner = "sap"
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now },
            isCurrentOwner = { it == currentOwner })

        weeks.onForeground("sap")
        runCurrent()
        currentOwner = "other"
        portal.pending.single().complete(listOf(course))
        runCurrent()

        assertNull(weeks.state.value.snapshot)
        assertEquals(listOf(course), store.snapshot("sap", thisWeek)?.courses)
    }

    @Test fun reopeningTheSameAccountKeepsTheWeekTheStudentSelected() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.onForeground("sap")
        runCurrent()
        portal.pending.single().complete(listOf(course))
        runCurrent()
        weeks.show("sap", nextWeek)
        runCurrent()
        weeks.onForeground("sap")
        runCurrent()

        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(listOf(thisWeek, nextWeek), portal.requests)
    }

    @Test fun renewingTheSameStudentsSessionRefreshesTheWeekTheyAreBrowsing() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        store.expireSession("sap", requireNotNull(store.session("sap", session.identity)))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.show("sap", nextWeek)
        runCurrent()
        assertTrue(weeks.state.value.needsLogin)
        assertEquals(emptyList<PortalWeek>(), portal.requests)

        weeks.authenticated(weeks.beginLogin("sap"), session)
        runCurrent()

        assertEquals(nextWeek, weeks.state.value.week)
        assertEquals(listOf(nextWeek), portal.requests)
        assertFalse(weeks.state.value.needsLogin)
    }

    @Test fun firstLoginRequestsTheCurrentWeek() = runTest {
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.show("sap", nextWeek)
        runCurrent()
        weeks.authenticated(weeks.beginLogin("sap"), session)
        runCurrent()

        assertEquals(thisWeek, weeks.state.value.week)
        assertEquals(listOf(thisWeek), portal.requests)
    }

    @Test fun aMalformedWeekResponseKeepsTheCachedCoursesAndTheirSuccessTime() = runTest {
        val cachedAt = Instant.parse("2026-12-01T01:00:00Z")
        store.saveSession(store.beginLogin("sap"), session)
        store.saveWeek("sap", requireNotNull(store.session("sap", session.identity)), nextWeek, listOf(course), cachedAt)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })

        weeks.show("sap", nextWeek)
        runCurrent()
        portal.pending.single().completeExceptionally(PortalRequestException("学校返回的课表格式异常"))
        runCurrent()

        assertEquals(listOf(course), weeks.state.value.snapshot?.courses)
        assertEquals(cachedAt.toEpochMilli(), weeks.state.value.snapshot?.updatedAtMillis)
        assertEquals("学校返回的课表格式异常", weeks.state.value.error)
        assertFalse(weeks.state.value.needsLogin)
    }

    @Test fun sharedCalendarDisplaysTeachingWeekAndSwitchingTermRequestsTargetWeek() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        val calendar = mapOf(
            "2025-2026-2" to "2026-02-23",
            "2026-2027-1" to "2026-08-31",
            "2026-2027-2" to "2027-02-22",
        )
        val weeks = QuickScheduleWeeks(
            store = store,
            portal = portal,
            scope = backgroundScope,
            now = { now },
            cachedCalendar = { calendar },
        )

        weeks.onForeground("sap")
        runCurrent()
        assertEquals("2026-2027-1", weeks.state.value.calendar.selectedTerm)
        assertEquals(14, weeks.state.value.calendar.teachingWeek)
        assertEquals(listOf(thisWeek), portal.requests)

        // 切到未来学期 → 定位该学期第 1 周（2027-02-22）并发出请求
        weeks.selectTerm("sap", "2026-2027-2")
        runCurrent()
        val springWeek1 = PortalWeek(LocalDate.of(2027, 2, 22))
        assertEquals("2026-2027-2", weeks.state.value.calendar.selectedTerm)
        assertEquals(1, weeks.state.value.calendar.teachingWeek)
        assertEquals(springWeek1, weeks.state.value.week)
        assertEquals(listOf(thisWeek, springWeek1), portal.requests)

        // 选该学期第 3 周 → 定位 2027-03-08 并发出请求
        weeks.selectTeachingWeek("sap", 3)
        runCurrent()
        val springWeek3 = PortalWeek(LocalDate.of(2027, 3, 8))
        assertEquals(3, weeks.state.value.calendar.teachingWeek)
        assertEquals(springWeek3, weeks.state.value.week)
        assertEquals(listOf(thisWeek, springWeek1, springWeek3), portal.requests)
    }

    @Test fun manualStartDateAndTotalWeeksUpdateTeachingWeekAndSurviveSharedCalendarRefresh() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        val refreshed = CompletableDeferred<Map<String, String>>()
        val weeks = QuickScheduleWeeks(
            store = store,
            portal = portal,
            scope = backgroundScope,
            now = { now },
            cachedCalendar = { mapOf("2026-2027-1" to "2026-08-31") },
            refreshCalendar = { refreshed.await() },
        )

        weeks.onForeground("sap")
        runCurrent()
        assertEquals(14, weeks.state.value.calendar.teachingWeek)

        weeks.updateTermSettings("sap", manualStartDate = "2026-09-07", totalWeeks = 18)
        assertEquals(13, weeks.state.value.calendar.teachingWeek)
        assertEquals(18, weeks.state.value.calendar.totalWeeks)
        assertTrue(weeks.state.value.calendar.isManualStartDate)

        // 共享校历后台刷新返回不同开学日时，不能覆盖用户手动设置
        refreshed.complete(mapOf("2026-2027-1" to "2026-08-24"))
        runCurrent()
        assertEquals(13, weeks.state.value.calendar.teachingWeek)
        assertEquals(LocalDate.of(2026, 9, 7), weeks.state.value.calendar.startDate)

        // 清除手动开学日后恢复跟随共享校历（2026-08-24 → 第 15 周）
        weeks.updateTermSettings("sap", manualStartDate = null, totalWeeks = 18)
        assertEquals(15, weeks.state.value.calendar.teachingWeek)
        assertFalse(weeks.state.value.calendar.isManualStartDate)
    }

    @Test fun missingCalendarAndStartDateStillDisplaysCoursesByPortalDates() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(
            store = store,
            portal = portal,
            scope = backgroundScope,
            now = { now },
            cachedCalendar = { emptyMap() },
            refreshCalendar = { emptyMap() },
        )

        weeks.onForeground("sap")
        runCurrent()
        portal.pending.single().complete(listOf(course))
        runCurrent()

        assertFalse(weeks.state.value.calendar.hasCalendar)
        assertNull(weeks.state.value.calendar.selectedTerm)
        assertNull(weeks.state.value.calendar.teachingWeek)
        assertEquals(thisWeek, weeks.state.value.week)
        assertEquals(listOf(course), weeks.state.value.snapshot?.courses)
    }

    @Test fun returningToCurrentWeekResetsSelectedTermAndRetryRefreshesCalendarAfterOfflineStart() = runTest {
        store.saveSession(store.beginLogin("sap"), session)
        val portal = RecordingPortal()
        var online = false
        val remoteCalendar = mapOf(
            "2026-2027-1" to "2026-08-31",
            "2026-2027-2" to "2027-02-22",
        )
        val weeks = QuickScheduleWeeks(
            store = store,
            portal = portal,
            scope = backgroundScope,
            now = { now },
            isOnline = { online },
            cachedCalendar = { emptyMap() },
            refreshCalendar = { remoteCalendar },
        )

        // 离线启动时无校历
        weeks.onForeground("sap")
        runCurrent()
        assertFalse(weeks.state.value.calendar.hasCalendar)
        assertTrue(weeks.state.value.hasIdentity)

        // 恢复联网后点击重试，应补刷共享校历并显示当前学期与教学周
        online = true
        weeks.refreshDisplayedWeek("sap")
        runCurrent()
        assertEquals("2026-2027-1", weeks.state.value.calendar.selectedTerm)
        assertEquals(14, weeks.state.value.calendar.teachingWeek)

        // 切到未来学期后再点“回到本周”，应恢复到当前学期与本周
        weeks.selectTerm("sap", "2026-2027-2")
        runCurrent()
        assertEquals("2026-2027-2", weeks.state.value.calendar.selectedTerm)
        weeks.goToCurrentWeek("sap")
        runCurrent()
        assertEquals("2026-2027-1", weeks.state.value.calendar.selectedTerm)
        assertEquals(14, weeks.state.value.calendar.teachingWeek)
        assertEquals(thisWeek, weeks.state.value.week)

        // 切换到另一个门户身份后，不继承上一身份选中的学期
        weeks.selectTerm("sap", "2026-2027-2")
        runCurrent()
        weeks.authenticated(weeks.beginLogin("sap"), PortalSession("student-2", "token-2"))
        runCurrent()
        assertEquals("2026-2027-1", weeks.state.value.calendar.selectedTerm)
    }

    private class RecordingPortal : QuickPortal {
        val requests = mutableListOf<PortalWeek>()
        val pending = mutableListOf<CompletableDeferred<List<PortalCourse>>>()

        override suspend fun fetchWeek(session: PortalSession, week: PortalWeek): List<PortalCourse> {
            requests += week
            val response = CompletableDeferred<List<PortalCourse>>()
            pending += response
            return response.await()
        }
    }
}
