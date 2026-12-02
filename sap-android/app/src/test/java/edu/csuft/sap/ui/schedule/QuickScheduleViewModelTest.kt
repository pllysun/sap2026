package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickScheduleViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val saved = mutableMapOf<String, String>()
    private val revoked = mutableSetOf<String>()
    private val now = Instant.parse("2026-12-01T02:30:00Z") // 2026-12-01 Beijing time (week 13)
    private val calendar = mapOf("2026-2027-1" to "2026-09-07")
    private val database = PortalCourse(
        date = "2026-12-01",
        name = "数据库",
        teacher = "陈老师",
        location = "明理楼101",
        startTime = "08:00:00",
        endTime = "09:40:00",
        sections = "1-2节",
    )
    private val os = PortalCourse(
        date = "2026-12-01",
        name = "操作系统",
        teacher = "李老师",
        location = "明理楼102",
        startTime = "10:00:00",
        endTime = "11:40:00",
        sections = "3-4节",
    )

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        CurrentAccount.set("sap-owner")
    }

    @After fun tearDown() {
        CurrentAccount.set(null)
        Dispatchers.resetMain()
    }

    private fun store() = QuickScheduleStore(
        read = saved::get,
        write = { k, v -> saved[k] = v },
        isRevoked = revoked::contains,
        setRevoked = { k, b -> if (b) revoked.add(k) else revoked.remove(k) },
    )

    @Test fun editHideRefreshWithRoomChangeAndRestoreWorkEndToEnd() = runTest(dispatcher) {
        val store = store()
        var portalCourses = listOf(database, os)
        val vm = QuickScheduleViewModel(
            storeProvider = { store },
            fetchWeek = { _, _ -> portalCourses },
            now = { now },
        )

        vm.authenticated(vm.beginLogin("sap-owner"), PortalSession("student-1", "token-1"))
        advanceUntilIdle()
        assertEquals(2, vm.state.value.resolved.visible.size)

        vm.editCourse(
            "sap-owner",
            database,
            PortalCourseEdit(
                name = "数据库（带实验报告）",
                teacher = "陈老师",
                location = "明理楼101",
                day = 2,
                startNode = 1,
                endNode = 2,
            ),
        )
        vm.hideCourse("sap-owner", os)
        assertEquals(1, vm.state.value.resolved.visible.size)
        assertEquals("数据库（带实验报告）", vm.state.value.resolved.visible.single().override?.edit?.name)
        assertEquals(1, vm.state.value.resolved.hidden.size)

        // Portal refreshes with updated classrooms for both courses.
        portalCourses = listOf(database.copy(location = "明理楼202"), os.copy(location = "明理楼303"))
        vm.refreshDisplayedWeek("sap-owner")
        advanceUntilIdle()

        assertEquals(1, vm.state.value.resolved.visible.size)
        assertEquals("数据库（带实验报告）", vm.state.value.resolved.visible.single().override?.edit?.name)
        assertEquals("明理楼202", vm.state.value.resolved.visible.single().base.location)
        assertEquals(1, vm.state.value.resolved.hidden.size)
        assertEquals("明理楼303", vm.state.value.resolved.hidden.single().base.location)

        // Restore edited course and hidden course -> both show latest portal base.
        vm.restoreCourse("sap-owner", vm.state.value.resolved.visible.single().base)
        vm.restoreCourse("sap-owner", vm.state.value.resolved.hidden.single().base)
        assertEquals(2, vm.state.value.resolved.visible.size)
        assertTrue(vm.state.value.resolved.hidden.isEmpty())
        assertEquals(listOf("明理楼202", "明理楼303"), vm.state.value.resolved.visible.map { it.base.location })
    }

    @Test fun loadsPortalScheduleAddsEditsDeletesCustomCourseAndSurvivesEmptyPortalWeek() = runTest(dispatcher) {
        val store = store()
        var portalResponse: List<PortalCourse> = listOf(database)
        val vm = QuickScheduleViewModel(
            storeProvider = { store },
            fetchWeek = { _, _ -> portalResponse },
            now = { now },
            isCurrentOwner = { it == "sap-1" },
            cachedCalendar = { calendar },
        )

        vm.authenticated(vm.beginLogin("sap-1"), PortalSession("student-1", "token-1"))
        advanceUntilIdle()
        assertEquals(listOf("数据库"), displayNames(vm.state.value))

        val added = CustomCourse(
            id = "custom-1", name = "算法讨论", teacher = "林老师", location = "求是楼203",
            day = 3, startNode = 3, endNode = 4, weeks = listOf(13, 14), colorIndex = 2,
        )
        vm.upsertCustomCourse("sap-1", added)
        assertEquals(listOf("数据库", "算法讨论"), displayNames(vm.state.value))

        val edited = added.copy(name = "算法进阶", location = "求是楼305")
        vm.upsertCustomCourse("sap-1", edited)
        assertEquals(listOf("数据库", "算法进阶"), displayNames(vm.state.value))

        portalResponse = emptyList()
        vm.refreshDisplayedWeek("sap-1")
        advanceUntilIdle()
        assertEquals(emptyList<PortalCourse>(), vm.state.value.snapshot?.courses)
        assertEquals(listOf("算法进阶"), displayNames(vm.state.value))

        vm.deleteCustomCourse("sap-1", added.id)
        assertEquals(emptyList<String>(), displayNames(vm.state.value))
    }

    @Test fun customCourseRemainsVisibleAcrossFlippedWeeksOfflineAndIsolatedPerStudent() = runTest(dispatcher) {
        val store = store()
        var failNetwork = false
        val vm = QuickScheduleViewModel(
            storeProvider = { store },
            fetchWeek = { _, week ->
                if (failNetwork) throw IOException("offline")
                if (week == PortalWeek(LocalDate.of(2026, 11, 30))) listOf(database) else emptyList()
            },
            now = { now },
            isCurrentOwner = { it == "sap-1" },
            cachedCalendar = { calendar },
        )

        vm.authenticated(vm.beginLogin("sap-1"), PortalSession("student-1", "token-1"))
        advanceUntilIdle()
        val custom = CustomCourse(
            id = "custom-1", name = "自习", day = 4, startNode = 5, endNode = 6, weeks = listOf(13, 14),
        )
        vm.upsertCustomCourse("sap-1", custom)

        failNetwork = true
        vm.shiftWeek("sap-1", 1)
        advanceUntilIdle()
        assertEquals(PortalWeek(LocalDate.of(2026, 12, 7)), vm.state.value.week)
        assertNull(vm.state.value.snapshot)
        assertNotNull(vm.state.value.error)
        assertEquals(listOf("自习"), displayNames(vm.state.value))

        failNetwork = false
        vm.authenticated(vm.beginLogin("sap-1"), PortalSession("student-2", "token-2"))
        advanceUntilIdle()
        assertEquals(emptyList<CustomCourse>(), vm.state.value.customCourses)

        vm.authenticated(vm.beginLogin("sap-1"), PortalSession("student-1", "token-1-new"))
        advanceUntilIdle()
        assertEquals(listOf(custom), vm.state.value.customCourses)
    }

    private fun displayNames(state: QuickScheduleWeeks.State): List<String> =
        QuickScheduleWeekCourses.build(
            week = state.week,
            portalCourses = state.snapshot?.courses.orEmpty(),
            customCourses = state.customCourses,
            semesterStartDate = state.semesterStartDate,
        ).placed.map { it.name }
}
