package edu.csuft.sap.data.schedule

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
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
class QuickScheduleDateViewTest {
    private val saved = mutableMapOf<String, String>()
    private val store = QuickScheduleStore(
        saved::get, { owner, data -> saved[owner] = data },
        isRevoked = { false }, setRevoked = { _, _ -> },
    )
    private val session = PortalSession("student-1", "fixture-token")
    private val now = Instant.parse("2026-12-01T02:00:00Z") // 2026-12-01 10:00 Asia/Shanghai
    private val crossMonthWeek = PortalWeek(LocalDate.of(2026, 11, 30))
    private val novCourse = PortalCourse("2026-11-30", "高等数学", "李老师", "明理楼101", "08:00", "09:40", "1-2")
    private val decCourse = PortalCourse("2026-12-01", "数据库", "陈老师", "明理楼202", "10:00", "11:40", "3-4")

    @Test fun dayChangeLabelsFollowSnapshotIndicesAfterHidingAnEarlierCourse() = runTest {
        val active = signInQuickSchedule(store, "sap", session)
        val moved = decCourse.copy(location = "博文楼 402")
        store.saveWeek("sap", active, crossMonthWeek, listOf(novCourse, decCourse), now)
        store.saveWeek("sap", active, crossMonthWeek, listOf(novCourse, moved), now.plusSeconds(60))
        store.hideCourse("sap", crossMonthWeek, novCourse)
        val weeks = QuickScheduleWeeks(store, RecordingPortal(), backgroundScope, now = { now }, isOnline = { false })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now }, isOnline = { false })
        calendar.selectDate("sap", LocalDate.parse(decCourse.date))
        runCurrent()

        val displayed = calendar.state.value
        assertEquals(moved.location, displayed.dayCourses.single().location)
        assertTrue(displayed.dayCourses.single().sourceId in displayed.changedCourseIds)
        assertTrue(displayed.editablePortalCourses.isEmpty())
    }

    @Test fun editingACalendarCourseUsesItsDateWeekWithoutSwitchingTheWeekGrid() = runTest {
        val activeSession = signInQuickSchedule(store, "sap", session)
        val date = LocalDate.of(2026, 12, 9)
        val dateWeek = PortalWeek.onDate(date)
        val unslotted = decCourse.copy(date = date.toString(), startTime = "12:20", endTime = "12:45", sections = "")
        store.saveWeek("sap", activeSession, crossMonthWeek, listOf(decCourse), now)
        store.saveWeek("sap", activeSession, dateWeek, listOf(unslotted), now)
        val weeks = QuickScheduleWeeks(store, RecordingPortal(), backgroundScope, now = { now }, isOnline = { false })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now }, isOnline = { false })
        weeks.onForeground("sap")
        calendar.selectDate("sap", date)
        runCurrent()

        val day = calendar.state.value
        val displayed = day.dayCourses.single()
        val editable = requireNotNull(day.editablePortalCourses[displayed.sourceId])
        assertEquals(unslotted, editable.base)

        weeks.editCourse(
            "sap", editable.base,
            PortalCourseEdit(name = unslotted.name, location = "新教室", day = 3, startNode = 3, endNode = 4),
            dateWeek, day.identity,
        )
        runCurrent()

        assertEquals(crossMonthWeek, weeks.state.value.week)
        assertTrue(store.overrides("sap", crossMonthWeek).isEmpty())
        assertEquals("新教室", calendar.state.value.dayCourses.single().location)
        assertEquals(3, calendar.state.value.dayCourses.single().startNode)
        assertTrue(store.overrides("sap", dateWeek).single().edit != null)
    }

    @Test fun monthViewShowsCachedWeeksDistinguishesUnsyncedFromFreeAndDoesNotPrefetch() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        store.saveWeek("sap", requestSession, crossMonthWeek, listOf(novCourse, decCourse), Instant.parse("2026-12-01T01:00:00Z"))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now })

        calendar.openMonth("sap", YearMonth.of(2026, 12))
        runCurrent()

        assertEquals(emptyList<PortalWeek>(), portal.requests)
        val decDays = calendar.state.value.monthDays.associateBy { it.date }
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 1), QuickCalendarDayStatus.HAS_COURSES, 1), decDays[LocalDate.of(2026, 12, 1)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 2), QuickCalendarDayStatus.FREE, 0), decDays[LocalDate.of(2026, 12, 2)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 6), QuickCalendarDayStatus.FREE, 0), decDays[LocalDate.of(2026, 12, 6)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 7), QuickCalendarDayStatus.UNSYNCED, 0), decDays[LocalDate.of(2026, 12, 7)])

        calendar.openMonth("sap", YearMonth.of(2026, 11))
        runCurrent()

        assertEquals(emptyList<PortalWeek>(), portal.requests)
        val novDays = calendar.state.value.monthDays.associateBy { it.date }
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 11, 30), QuickCalendarDayStatus.HAS_COURSES, 1), novDays[LocalDate.of(2026, 11, 30)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 11, 29), QuickCalendarDayStatus.UNSYNCED, 0), novDays[LocalDate.of(2026, 11, 29)])
    }

    @Test fun enteringUncachedDateRequestsOnlyItsWeekAndSharesCacheWithWeekSchedule() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        store.saveWeek("sap", requestSession, crossMonthWeek, listOf(novCourse, decCourse), Instant.parse("2026-12-01T01:00:00Z"))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now })

        // 已缓存的跨月周日期直接展示本机课程，不再发请求。
        calendar.selectDate("sap", LocalDate.of(2026, 11, 30))
        runCurrent()
        assertEquals(emptyList<PortalWeek>(), portal.requests)
        assertEquals(listOf(novCourse.name), calendar.state.value.dayCourses.map { it.name })
        assertFalse(calendar.state.value.loading)

        // 进入未缓存日期只请求它所在的一周，不预取整月，也不改变周课表正在浏览的周。
        val nextWeek = PortalWeek(LocalDate.of(2026, 12, 7))
        calendar.selectDate("sap", LocalDate.of(2026, 12, 9))
        runCurrent()
        assertEquals(listOf(nextWeek), portal.requests)
        assertNull(calendar.state.value.snapshot)
        assertTrue(calendar.state.value.loading)
        assertEquals(crossMonthWeek, weeks.state.value.week)

        val wedCourse = PortalCourse("2026-12-09", "操作系统", "王老师", "求是楼301", "14:00", "15:40", "5-6")
        portal.pending.single().complete(listOf(wedCourse))
        runCurrent()

        assertFalse(calendar.state.value.loading)
        assertEquals(listOf(wedCourse.name), calendar.state.value.dayCourses.map { it.name })
        assertEquals(listOf(wedCourse), store.snapshot("sap", nextWeek)?.courses)
        val decDays = calendar.state.value.monthDays.associateBy { it.date }
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 9), QuickCalendarDayStatus.HAS_COURSES, 1), decDays[LocalDate.of(2026, 12, 9)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 10), QuickCalendarDayStatus.FREE, 0), decDays[LocalDate.of(2026, 12, 10)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 14), QuickCalendarDayStatus.UNSYNCED, 0), decDays[LocalDate.of(2026, 12, 14)])
    }

    @Test fun offlineModeShowsCachedCrossMonthWeekAndMarksUncachedDatesUnsynced() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        store.saveWeek("sap", requestSession, crossMonthWeek, listOf(novCourse, decCourse), Instant.parse("2026-12-01T01:00:00Z"))
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now }, isOnline = { false })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now }, isOnline = { false })

        weeks.onForeground("sap")
        calendar.selectDate("sap", LocalDate.of(2026, 11, 30))
        runCurrent()

        // 周课表与日期视图在离线时展示同一份跨月周本机缓存，不发网络请求。
        assertEquals(emptyList<PortalWeek>(), portal.requests)
        assertEquals(listOf(novCourse, decCourse), weeks.state.value.snapshot?.courses)
        assertEquals(listOf(novCourse.name), calendar.state.value.dayCourses.map { it.name })
        assertTrue(calendar.state.value.offline)
        assertFalse(calendar.state.value.loading)

        // 同一跨月周已缓存的无课日期显示无课（snapshot 非空、dayCourses 为空）。
        calendar.selectDate("sap", LocalDate.of(2026, 12, 2))
        runCurrent()
        assertEquals(crossMonthWeek, PortalWeek.onDate(calendar.state.value.date))
        assertEquals(store.snapshot("sap", crossMonthWeek), calendar.state.value.snapshot)
        assertEquals(emptyList<DisplayCourse>(), calendar.state.value.dayCourses)

        // 未缓存日期在离线时显示未同步（snapshot 为空），不发网络请求。
        calendar.selectDate("sap", LocalDate.of(2026, 12, 9))
        runCurrent()
        assertEquals(emptyList<PortalWeek>(), portal.requests)
        assertNull(calendar.state.value.snapshot)
        assertTrue(calendar.state.value.offline)
        assertFalse(calendar.state.value.loading)
    }

    @Test fun weekScheduleFetchUpdatesCalendarAndSameWeekDateSwitchesReuseInFlightRequest() = runTest {
        signInQuickSchedule(store, "sap", session)
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now })

        // 月历先打开 12 月，此时尚未缓存。
        calendar.openMonth("sap", YearMonth.of(2026, 12))
        runCurrent()
        assertEquals(emptyList<PortalWeek>(), portal.requests)
        assertEquals(QuickCalendarDayStatus.UNSYNCED, calendar.state.value.monthDays.first().status)

        // 在周课表拉取跨月周后，月历和日期视图立即同步看到同一份缓存。
        weeks.show("sap", crossMonthWeek)
        runCurrent()
        portal.pending[0].complete(listOf(novCourse, decCourse))
        runCurrent()

        val decDays = calendar.state.value.monthDays.associateBy { it.date }
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 1), QuickCalendarDayStatus.HAS_COURSES, 1), decDays[LocalDate.of(2026, 12, 1)])
        assertEquals(QuickCalendarDay(LocalDate.of(2026, 12, 2), QuickCalendarDayStatus.FREE, 0), decDays[LocalDate.of(2026, 12, 2)])

        // 连续切到同一未缓存周的不同日期，合并为单次请求。
        val nextWeek = PortalWeek(LocalDate.of(2026, 12, 7))
        calendar.selectDate("sap", LocalDate.of(2026, 12, 8))
        calendar.selectDate("sap", LocalDate.of(2026, 12, 10))
        runCurrent()
        assertEquals(listOf(crossMonthWeek, nextWeek), portal.requests)
        assertTrue(calendar.state.value.loading)

        val thuCourse = PortalCourse("2026-12-10", "计算机网络", "周老师", "求是楼105", "08:00", "09:40", "1-2")
        portal.pending[1].complete(listOf(thuCourse))
        runCurrent()
        assertFalse(calendar.state.value.loading)
        assertEquals(listOf(thuCourse.name), calendar.state.value.dayCourses.map { it.name })
    }

    @Test fun loggingInFromAnUncachedDateFetchesThatDatesWeekAndKeepsAccountIsolation() = runTest {
        var currentOwner = "sap"
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now }, isCurrentOwner = { it == currentOwner })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now }, isCurrentOwner = { it == currentOwner })

        val nextWeek = PortalWeek(LocalDate.of(2026, 12, 7))
        calendar.selectDate("sap", LocalDate.of(2026, 12, 9))
        runCurrent()
        assertTrue(calendar.state.value.needsLogin)
        assertEquals(emptyList<PortalWeek>(), portal.requests)

        // 从日期视图完成登录后，请求本周和用户已选中的未缓存日期所在周。
        calendar.authenticated(weeks.beginLogin("sap"), session)
        runCurrent()
        assertEquals(listOf(crossMonthWeek, nextWeek), portal.requests)
        assertFalse(calendar.state.value.needsLogin)

        // 请求未返回前切换 SAP 账号，旧账号响应只写入旧账号缓存，不污染当前视图。
        currentOwner = "other"
        portal.pending.forEach { it.complete(listOf(PortalCourse("2026-12-09", "操作系统", "王老师", "求是楼301", "14:00", "15:40", "5-6"))) }
        runCurrent()

        assertNull(calendar.state.value.snapshot)
        assertEquals(1, store.snapshot("sap", nextWeek)?.courses?.size)
    }

    @Test fun loggingInFromCalendarRefreshesWeekScheduleSnapshotAndAvoidsStuckUnsyncedWeek() = runTest {
        val otherStudent = PortalSession("student-2", "fixture-token-2")
        val portal = RecordingPortal()
        val weeks = QuickScheduleWeeks(store, portal, backgroundScope, now = { now })
        val calendar = QuickScheduleDateView(store, weeks, backgroundScope, now = { now })

        // 先在周课表打开本周（尚未登录，snapshot 为空）。
        weeks.onForeground("sap")
        runCurrent()
        assertTrue(weeks.state.value.needsLogin)
        assertNull(weeks.state.value.snapshot)

        // 从跨周日历重登，同时启动本周和所选日期的同步。
        val nextWeek = PortalWeek(LocalDate.of(2026, 12, 7))
        calendar.selectDate("sap", LocalDate.of(2026, 12, 9))
        calendar.authenticated(weeks.beginLogin("sap"), otherStudent)
        runCurrent()
        assertEquals(listOf(crossMonthWeek, nextWeek), portal.requests)
        assertFalse(weeks.state.value.needsLogin)

        // 恢复周课表时复用正在同步的本周请求。
        weeks.onForeground("sap")
        runCurrent()
        assertEquals(listOf(crossMonthWeek, nextWeek), portal.requests)
        assertTrue(weeks.state.value.loading)
    }

    @Test fun dateAndMonthUseTheSameLocalEditsAsTheWeekSchedule() = runTest {
        val requestSession = signInQuickSchedule(store, "sap", session)
        val day = LocalDate.of(2026, 12, 1)
        val hidden = decCourse.copy(name = "隐藏课程", startTime = "14:00", endTime = "15:40", sections = "5-6")
        store.saveWeek("sap", requestSession, crossMonthWeek, listOf(decCourse, hidden), now)
        val weeks = QuickScheduleWeeks(store, RecordingPortal(), backgroundScope, now = { now })
        val dateView = QuickScheduleDateView(store, weeks, backgroundScope, now = { now })
        weeks.onForeground("sap")
        dateView.selectDate("sap", day)
        runCurrent()

        weeks.editCourse(
            "sap", decCourse,
            PortalCourseEdit("改名后的课", decCourse.teacher, "新教室", 2, 3, 4),
        )
        weeks.hideCourse("sap", hidden)
        weeks.upsertCustomCourse(
            "sap", CustomCourse(id = "self", name = "自习", day = 2, startNode = 7, endNode = 8, weeks = listOf(1)),
        )
        weeks.savePeriodTimes("sap", session.identity, Periods.FULL_TEMPLATE.map {
            if (it.node == 3) it.copy(start = "10:25") else it
        })
        runCurrent()

        val state = dateView.state.value
        assertEquals(listOf("改名后的课", "自习"), state.dayCourses.map { it.name })
        assertEquals("新教室", state.dayCourses.first().location)
        assertEquals("10:25", state.dayCourses.first().effectiveTiming().start.toString())
        assertEquals(2, state.monthDays.first { it.date == day }.courseCount)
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
