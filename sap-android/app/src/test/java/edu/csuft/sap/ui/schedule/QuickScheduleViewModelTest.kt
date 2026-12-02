package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.schedule.CustomCourse
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.QuickScheduleWeekCourses
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickScheduleViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val saved = mutableMapOf<String, String>()
    private val revoked = mutableSetOf<String>()
    private val store = QuickScheduleStore(
        read = saved::get,
        write = { owner, data -> saved[owner] = data },
        isRevoked = revoked::contains,
        setRevoked = { owner, blocked -> if (blocked) revoked.add(owner) else revoked.remove(owner) },
    )
    private val now = Instant.parse("2026-12-01T02:30:00Z") // 2026-12-01 Beijing time (week 13)
    private val calendar = mapOf("2026-2027-1" to "2026-09-07")
    private val portalCourse = PortalCourse(
        date = "2026-12-01", name = "数据库", teacher = "陈老师", location = "明理楼101",
        startTime = "08:00", endTime = "09:40", sections = "1-2",
    )

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test fun loadsPortalScheduleAddsEditsDeletesCustomCourseAndSurvivesEmptyPortalWeek() = runTest {
        var portalResponse: List<PortalCourse> = listOf(portalCourse)
        val vm = QuickScheduleViewModel(
            store = store,
            fetchWeek = { _, _ -> portalResponse },
            currentAccountKey = { "sap-1" },
            clock = { now },
            calendarDates = { calendar },
            ioDispatcher = dispatcher,
        )

        vm.authenticated("sap-1", PortalSession("student-1", "token-1"))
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
        vm.retry("sap-1")
        assertEquals(emptyList<PortalCourse>(), vm.state.value.snapshot?.courses)
        assertEquals(listOf("算法进阶"), displayNames(vm.state.value))

        vm.deleteCustomCourse("sap-1", added.id)
        assertEquals(emptyList<String>(), displayNames(vm.state.value))
    }

    @Test fun customCourseRemainsVisibleAcrossFlippedWeeksOfflineAndIsolatedPerStudent() = runTest {
        var failNetwork = false
        val vm = QuickScheduleViewModel(
            store = store,
            fetchWeek = { _, week ->
                if (failNetwork) throw IOException("offline")
                if (week == PortalWeek(LocalDate.of(2026, 11, 30))) listOf(portalCourse) else emptyList()
            },
            currentAccountKey = { "sap-1" },
            clock = { now },
            calendarDates = { calendar },
            ioDispatcher = dispatcher,
        )

        vm.authenticated("sap-1", PortalSession("student-1", "token-1"))
        val custom = CustomCourse(
            id = "custom-1", name = "自习", day = 4, startNode = 5, endNode = 6, weeks = listOf(13, 14),
        )
        vm.upsertCustomCourse("sap-1", custom)

        failNetwork = true
        vm.shiftWeek("sap-1", 1)
        assertEquals(PortalWeek(LocalDate.of(2026, 12, 7)), vm.state.value.week)
        assertNull(vm.state.value.snapshot)
        assertNotNull(vm.state.value.error)
        assertEquals(listOf("自习"), displayNames(vm.state.value))

        failNetwork = false
        vm.authenticated("sap-1", PortalSession("student-2", "token-2"))
        assertEquals(emptyList<CustomCourse>(), vm.state.value.customCourses)

        vm.authenticated("sap-1", PortalSession("student-1", "token-1-new"))
        assertEquals(listOf(custom), vm.state.value.customCourses)
    }

    private fun displayNames(state: QuickScheduleViewModel.UiState): List<String> =
        QuickScheduleWeekCourses.build(
            week = state.week,
            portalCourses = state.snapshot?.courses.orEmpty(),
            customCourses = state.customCourses,
            semesterStartDate = state.semesterStartDate,
        ).placed.map { it.name }
}
