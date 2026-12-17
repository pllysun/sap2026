package edu.csuft.sap.ui.grade

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.account.JwMfaState
import edu.csuft.sap.data.local.GradeCache
import edu.csuft.sap.data.local.JwCacheStore
import edu.csuft.sap.data.remote.Outcome
import edu.csuft.sap.data.remote.dto.GradeDto
import edu.csuft.sap.data.repository.GradeSnapshot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GradeViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val active = MutableStateFlow<String?>("jw-a")
    private var now = 1000L
    private var hasAccess by mutableStateOf(true)
    private var saved: String? = null
    private val original = listOf(GradeDto(courseName = "数据库", score = "及格"))
    private lateinit var vm: GradeViewModel

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        CurrentAccount.set("sap-a")
    }

    @After fun tearDown() {
        if (::vm.isInitialized) vm.viewModelScope.cancel()
        ConnectivityState.online = true
        Snapshot.sendApplyNotifications()
        CurrentAccount.set(null)
        Dispatchers.resetMain()
    }

    private fun cache() = JwCacheStore(read = { saved }, write = { saved = it }, now = { now })

    private fun open(fetch: suspend (String) -> Outcome<GradeSnapshot>) {
        vm = GradeViewModel(active, MutableStateFlow(0L), cache(), fetch, hasAccess = { hasAccess })
        vm.open()
    }

    private fun success(items: List<GradeDto>, refreshedAt: Long? = null) =
        Outcome.Success(GradeSnapshot(items, refreshedAt))

    @Test fun responseDuringNetworkLossCannotLeaveSyncStuckOrClearTheCache() = runTest(dispatcher) {
        cache().saveGrades("jw-a", original)
        val response = CompletableDeferred<Unit>()
        open {
            response.await()
            success(emptyList())
        }
        advanceUntilIdle()
        now = 2000L
        vm.sync()
        advanceUntilIdle()
        assertTrue(vm.state.value.syncing)

        // 网络事件与请求回调可能先后到达，Compose 的状态观察者尚未收到通知。
        ConnectivityState.online = false
        response.complete(Unit)
        advanceUntilIdle()
        assertFalse(vm.state.value.syncing)
        assertEquals(original, vm.state.value.grades)
        assertEquals(1000L, vm.state.value.syncedAt)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
        ConnectivityState.online = true
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        assertEquals(original, vm.state.value.grades)
        assertEquals(1000L, vm.state.value.syncedAt)
        vm.sync()
        advanceUntilIdle()
        assertEquals(GradeCache(emptyList(), 2000L), cache().grades("jw-a"))
    }

    @Test fun firstFailureHasNoSuccessfulTimestampAndCanRetry() = runTest(dispatcher) {
        var response: Outcome<GradeSnapshot> = Outcome.Error("查询结果缺页")
        open { response }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        assertEquals("查询结果缺页", vm.state.value.error)
        assertTrue(vm.state.value.grades.isEmpty())
        assertNull(vm.state.value.syncedAt)
        assertNull(cache().grades("jw-a"))

        now = 2000L
        response = success(original)
        vm.sync()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertEquals(original, vm.state.value.grades)
        assertEquals(2000L, vm.state.value.syncedAt)
        assertEquals(GradeCache(original, 2000L), cache().grades("jw-a"))
    }

    @Test fun confirmedEmptyClearsOnlyTheSelectedGradeAccountAndSurvivesReopening() = runTest(dispatcher) {
        CurrentAccount.set("sap-b")
        cache().saveGrades("jw-a", original)
        CurrentAccount.set("sap-a")
        cache().saveGrades("jw-a", original)
        cache().saveGrades("jw-b", original)
        open { success(emptyList()) }
        advanceUntilIdle()
        assertEquals(original, vm.state.value.grades)

        now = 2000L
        vm.sync()
        advanceUntilIdle()
        assertNull(vm.state.value.error)
        assertTrue(vm.state.value.grades.isEmpty())
        assertEquals(2000L, vm.state.value.syncedAt)
        assertEquals(GradeCache(emptyList(), 2000L), cache().grades("jw-a"))
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-b"))

        vm.close()
        advanceUntilIdle()
        now = 3000L
        vm.open()
        advanceUntilIdle()
        assertTrue(vm.state.value.grades.isEmpty())
        assertEquals(2000L, vm.state.value.syncedAt)
        CurrentAccount.set("sap-b")
        advanceUntilIdle()
        assertEquals(original, vm.state.value.grades)
        assertEquals(1000L, vm.state.value.syncedAt)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
    }

    @Test fun incompleteRefreshKeepsAllRowsAndOriginalTimeWhenReopened() = runTest(dispatcher) {
        val rows = List(240) { index ->
            GradeDto(
                courseName = "课程 $index",
                term = if (index < 200) "2025-2026-2" else "2025-2026-1",
                score = "0",
                flag = "缓考",
            )
        }
        cache().saveGrades("jw-a", original)
        var response: Outcome<GradeSnapshot> = success(rows)
        open { response }
        advanceUntilIdle()
        now = 2000L
        vm.sync()
        advanceUntilIdle()

        val complete = GradeCache(rows, 2000L)
        assertEquals(complete, cache().grades("jw-a"))
        assertEquals(rows, vm.state.value.grades)
        val stats = computeGradeStats(vm.state.value.grades)
        assertEquals(240, stats.totalCourses)
        assertEquals(listOf(40, 200), stats.terms.map { it.courses })
        for (reason in listOf("第二页超时", "第二页提前为空", "一个学期未成功取回")) {
            now += 1000L
            response = Outcome.Error(reason)
            vm.sync()
            advanceUntilIdle()
            val failed = vm.state.value
            assertTrue(failed.error?.contains("刷新失败") == true)
            assertTrue(failed.error?.contains(reason) == true)
            assertEquals(rows, failed.grades)
            assertEquals(2000L, failed.syncedAt)
            assertEquals(complete, cache().grades("jw-a"))
            vm.close()
            advanceUntilIdle()
            vm.open()
            advanceUntilIdle()
            assertEquals(rows, vm.state.value.grades)
            assertEquals(2000L, vm.state.value.syncedAt)
            assertNull(vm.state.value.error)
        }
    }

    @Test fun immediateReopenAfterFailedRefreshRestoresTheLastCompleteResult() = runTest(dispatcher) {
        cache().saveGrades("jw-a", original)
        open { Outcome.Error("缺页") }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        assertTrue(vm.state.value.error?.contains("缺页") == true)

        // 例如屏幕旋转，旧页面退出与新页面进入之间没有事件循环。
        vm.close()
        vm.open()
        advanceUntilIdle()
        assertEquals(original, vm.state.value.grades)
        assertEquals(1000L, vm.state.value.syncedAt)
        assertNull(vm.state.value.error)
    }

    @Test fun failedRefreshAfterConfirmedEmptyDoesNotAdvanceTheTimestamp() = runTest(dispatcher) {
        cache().saveGrades("jw-a", emptyList())
        open { Outcome.Error("第二页超时") }
        advanceUntilIdle()
        now = 2000L
        vm.sync()
        advanceUntilIdle()
        assertEquals("第二页超时", vm.state.value.error)
        assertTrue(vm.state.value.grades.isEmpty())
        assertEquals(1000L, vm.state.value.syncedAt)
        assertEquals(GradeCache(emptyList(), 1000L), cache().grades("jw-a"))
    }

    @Test fun openingSwitchingReconnectingAndOtherMfaDoNotQuery() = runTest(dispatcher) {
        var calls = 0
        open { calls++; success(original) }
        advanceUntilIdle()
        assertNull(vm.state.value.syncedAt)
        active.value = "jw-b"
        ConnectivityState.online = false
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        ConnectivityState.online = true
        Snapshot.sendApplyNotifications()
        JwMfaState.passed()
        advanceUntilIdle()
        assertEquals(0, calls)

        vm.sync()
        advanceUntilIdle()
        assertEquals(1, calls)
    }

    @Test fun reusedSuccessPreservesBackendRefreshTimeOnScreenAndOnDisk() = runTest(dispatcher) {
        open { success(original, refreshedAt = 1000L) }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        now = 5000L
        vm.sync()
        advanceUntilIdle()
        assertEquals(1000L, vm.state.value.syncedAt)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
    }

    @Test fun onlyTheGradeChallengeCanResumeTheOriginalSyncOnce() = runTest(dispatcher) {
        val challenge = JwMfaState.Challenge("grade", "")
        var calls = 0
        open {
            calls++
            if (calls == 1) Outcome.Error("短信验证", 428, jwChallenge = challenge) else success(original)
        }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        assertEquals(challenge, vm.state.value.challenge)
        JwMfaState.passed()
        vm.finishVerification(challenge.copy(challengeId = "exam"), verified = true)
        advanceUntilIdle()
        assertEquals(1, calls)
        vm.finishVerification(challenge, verified = true)
        vm.finishVerification(challenge, verified = true)
        advanceUntilIdle()
        assertEquals(2, calls)
        assertNull(vm.state.value.challenge)
        assertEquals(original, vm.state.value.grades)
    }

    @Test fun canceledOrSwitchedVerificationCannotResume() = runTest(dispatcher) {
        var calls = 0
        open {
            calls++
            Outcome.Error("短信验证", 428, jwChallenge = JwMfaState.Challenge("grade", ""))
        }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        val canceled = checkNotNull(vm.state.value.challenge)
        vm.finishVerification(canceled, verified = false)
        advanceUntilIdle()
        assertFalse(vm.state.value.syncing)
        vm.sync()
        advanceUntilIdle()
        val switched = checkNotNull(vm.state.value.challenge)
        active.value = "jw-b"
        vm.finishVerification(switched, verified = false, reason = "绑定已失效")
        advanceUntilIdle()
        assertEquals(2, calls)
        assertNull(vm.state.value.challenge)
        assertNull(vm.state.value.error)
        assertNull(cache().grades("jw-b"))
    }

    @Test fun permissionLossCancelsPendingVerification() = runTest(dispatcher) {
        var calls = 0
        open {
            calls++
            Outcome.Error("短信验证", 428, jwChallenge = JwMfaState.Challenge("grade", ""))
        }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        val challenge = checkNotNull(vm.state.value.challenge)
        hasAccess = false
        Snapshot.sendApplyNotifications()
        advanceUntilIdle()
        vm.finishVerification(challenge, verified = true)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertNull(vm.state.value.challenge)
        assertFalse(vm.state.value.syncing)
    }

    @Test fun serverRevocationEndsVerificationAndPreservesTheOldGrades() = runTest(dispatcher) {
        cache().saveGrades("jw-a", original)
        var calls = 0
        open {
            calls++
            Outcome.Error("短信验证", 428, jwChallenge = JwMfaState.Challenge("grade", ""))
        }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        val challenge = checkNotNull(vm.state.value.challenge)
        vm.finishVerification(challenge, verified = false, reason = "教务账号绑定已失效")
        vm.finishVerification(challenge, verified = true)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertNull(vm.state.value.challenge)
        assertEquals("教务账号绑定已失效", vm.state.value.error)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
    }

    @Test fun lateEmptyResponseCannotClearGradesAfterSwitchingAwayAndBack() = runTest(dispatcher) {
        cache().saveGrades("jw-a", original)
        cache().saveGrades("jw-b", emptyList())
        val response = CompletableDeferred<Unit>()
        open {
            withContext(NonCancellable) { response.await() }
            success(emptyList())
        }
        advanceUntilIdle()
        vm.sync()
        advanceUntilIdle()
        active.value = "jw-b"
        advanceUntilIdle()
        active.value = "jw-a"
        advanceUntilIdle()
        now = 2000L
        response.complete(Unit)
        advanceUntilIdle()

        assertEquals(original, vm.state.value.grades)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
    }

    @Test fun firstExportJoinsPendingSyncThenUsesOneFixedSnapshot() = runTest(dispatcher) {
        var calls = 0
        val reply = CompletableDeferred<Unit>()
        open {
            calls++
            reply.await()
            success(original, refreshedAt = 1000L)
        }
        advanceUntilIdle()
        assertEquals(0, calls)

        vm.sync()
        vm.requestExport()
        vm.requestExport()
        testScheduler.runCurrent()
        assertEquals(1, calls)
        assertNull(vm.takeExport())
        reply.complete(Unit)
        advanceUntilIdle()

        val export = checkNotNull(vm.takeExport())
        assertEquals(original, export.grades)
        assertEquals(1000L, vm.state.value.syncedAt)
        assertNull(vm.state.value.exportNotice)
        assertNull(vm.takeExport())
        assertTrue(vm.isExportCurrent(export))
        active.value = "jw-b"
        assertFalse(vm.isExportCurrent(export))
    }

    @Test fun incompleteRefreshExportsOnlyOwnLastCompleteCacheAndShowsThreeSecondNotice() = runTest(dispatcher) {
        cache().saveGrades("jw-a", original)
        cache().saveGrades("jw-b", listOf(GradeDto(courseName = "另一账号成绩")))
        now = 601001L
        open { Outcome.Error("学校第二页缺失", 500) }
        advanceUntilIdle()
        vm.requestExport()
        testScheduler.runCurrent()

        assertEquals("刷新失败，已使用上次同步的成绩", vm.state.value.exportNotice)
        assertEquals(1000L, vm.state.value.syncedAt)
        assertEquals(original, checkNotNull(vm.takeExport()).grades)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
        advanceTimeBy(2999)
        assertTrue(vm.state.value.exportNotice != null)
        advanceTimeBy(1)
        testScheduler.runCurrent()
        assertNull(vm.state.value.exportNotice)
    }

    @Test fun failureWithoutCacheAndConfirmedEmptyDoNotOpenExport() = runTest(dispatcher) {
        var result: Outcome<GradeSnapshot> = Outcome.Error("第二页缺失", 500)
        open { result }
        advanceUntilIdle()
        vm.requestExport()
        advanceUntilIdle()
        assertNull(vm.takeExport())
        assertEquals("第二页缺失", vm.state.value.error)
        assertTrue(vm.state.value.retryExport)

        cache().saveGrades("jw-a", original)
        result = success(emptyList(), refreshedAt = 2000)
        vm.requestExport()
        testScheduler.runCurrent()
        assertNull(vm.takeExport())
        assertEquals("暂无成绩", vm.state.value.exportNotice)
        assertEquals(GradeCache(emptyList(), 2000L), cache().grades("jw-a"))
    }

    @Test fun exportVerificationCanContinueOnceAndCancellationNeverUsesCache() = runTest(dispatcher) {
        var calls = 0
        val challenge = JwMfaState.Challenge("grade", "")
        cache().saveGrades("jw-a", original)
        open {
            calls++
            if (calls < 3) Outcome.Error("短信验证", 428, jwChallenge = challenge) else success(original)
        }
        advanceUntilIdle()
        vm.requestExport()
        testScheduler.runCurrent()
        vm.finishVerification(challenge, verified = false)
        advanceUntilIdle()
        assertEquals(1, calls)
        assertNull(vm.takeExport())
        assertNull(vm.state.value.exportNotice)

        vm.requestExport()
        testScheduler.runCurrent()
        vm.finishVerification(challenge, verified = true)
        vm.finishVerification(challenge, verified = true)
        advanceUntilIdle()
        assertEquals(3, calls)
        assertEquals(original, checkNotNull(vm.takeExport()).grades)
        assertNull(vm.takeExport())
    }

    @Test fun serverAuthorizationFailureNeverUsesCache() = runTest(dispatcher) {
        cache().saveGrades("jw-a", original)
        open { Outcome.Error("绑定已失效", 403) }
        advanceUntilIdle()
        vm.requestExport()
        advanceUntilIdle()
        assertNull(vm.takeExport())
        assertNull(vm.state.value.exportNotice)
        assertTrue(vm.state.value.error?.contains("绑定已失效") == true)
        assertEquals(GradeCache(original, 1000L), cache().grades("jw-a"))
    }

}
