package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalCourseEdit
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickScheduleStore
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickScheduleViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val saved = mutableMapOf<String, String>()
    private val revoked = mutableSetOf<String>()
    private val now = Instant.parse("2026-12-01T02:00:00Z")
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

        vm.authenticated("sap-owner", PortalSession("student-1", "token-1"))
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
        vm.retry("sap-owner")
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
}
