package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QuickScheduleViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val saved = mutableMapOf<String, String>()
    private val revoked = mutableSetOf<String>()
    private val store = openStore()
    private var now = Instant.parse("2026-12-01T02:30:00Z")
    private val thisWeek = PortalWeek.containing(now)
    private val anna = PortalSession("student-a", "token-a", "学生甲")
    private val bo = PortalSession("student-b", "token-b", "学生乙")
    private val annaCourse = PortalCourse("2026-12-01", "数据库", "", "101", "", "", "1-2")
    private val boCourse = annaCourse.copy(name = "数据结构", location = "202")
    private val requests = mutableListOf<Fetch>()
    private lateinit var vm: QuickScheduleViewModel

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        CurrentAccount.set("sap-a")
        vm = QuickScheduleViewModel(store, { session, week ->
            val fetch = Fetch(session, week)
            requests += fetch
            fetch.result.await()
        }, { now })
    }

    @After fun tearDown() {
        vm.close()
        dispatcher.scheduler.runCurrent()
        CurrentAccount.set(null)
        Dispatchers.resetMain()
    }

    @Test fun addingAndSelectingRetainsSessionsCoursesSettingsAndUpdateTimesAfterReopen() {
        authenticate("sap-a", anna)
        complete(annaCourse)
        val first = vm.state.value.snapshot
        val annaSettings = defaultQuickScheduleSettings.copy(showWeekend = false, hideLocation = true)
        vm.saveSettings("sap-a", anna.identity, annaSettings)

        now = now.plusSeconds(75)
        authenticate("sap-a", bo)
        assertNull(vm.state.value.snapshot)
        assertEquals(defaultQuickScheduleSettings, vm.state.value.settings)
        complete(boCourse)
        val second = vm.state.value.snapshot
        val boSettings = defaultQuickScheduleSettings.copy(hideTeacher = true)
        vm.saveSettings("sap-a", bo.identity, boSettings)

        vm.selectIdentity("sap-a", anna.identity)
        assertEquals(listOf("学生甲", "学生乙"), vm.state.value.identities.map { it.label })
        assertEquals(thisWeek, vm.state.value.week)
        assertEquals(first, vm.state.value.snapshot)
        assertEquals(annaSettings, vm.state.value.settings)

        vm.saveSettings("sap-a", bo.identity, annaSettings)
        vm.selectIdentity("sap-a", bo.identity)
        dispatcher.scheduler.runCurrent()
        assertEquals(second, vm.state.value.snapshot)
        assertEquals(boSettings, vm.state.value.settings)
        assertEquals(listOf(anna.token, bo.token), requests.map { it.session.token })
        assertEquals(listOf(thisWeek, thisWeek), requests.map { it.week })
        assertEquals(first!!.updatedAtMillis + 75_000, second!!.updatedAtMillis)

        val reopened = openStore()
        assertEquals(bo.identity, reopened.selectedIdentity("sap-a"))
        assertEquals(anna.token, reopened.session("sap-a", anna.identity)?.token)
        assertEquals(bo.token, reopened.session("sap-a", bo.identity)?.token)
        assertEquals(annaSettings, reopened.settings("sap-a", anna.identity))
        assertEquals(boSettings, reopened.settings("sap-a", bo.identity))
    }

    @Test fun lateSuccessOnlyUpdatesTheOriginatingStudentAndSwitchingBackReusesThatCache() {
        authenticate("sap-a", anna)
        dispatcher.scheduler.runCurrent()
        authenticate("sap-a", bo)
        complete(boCourse)
        val visible = vm.state.value

        requests.first().result.complete(listOf(annaCourse))
        dispatcher.scheduler.runCurrent()

        assertEquals(visible, vm.state.value)
        assertEquals(listOf(annaCourse), store.snapshot("sap-a", thisWeek, anna.identity)?.courses)
        vm.selectIdentity("sap-a", anna.identity)
        assertEquals(listOf(annaCourse), vm.state.value.snapshot?.courses)
    }

    @Test fun latePortalExpiryDoesNotReplaceAnotherStudentsLoadingOrErrorState() {
        authenticate("sap-a", anna)
        dispatcher.scheduler.runCurrent()
        authenticate("sap-a", bo)
        dispatcher.scheduler.runCurrent()
        vm.selectIdentity("sap-a", anna.identity)
        vm.selectIdentity("sap-a", bo.identity)
        dispatcher.scheduler.runCurrent()
        val visible = vm.state.value
        assertTrue(visible.loading)
        assertEquals(2, requests.size)

        requests.first().result.completeExceptionally(PortalRequestException("登录过期", sessionExpired = true))
        dispatcher.scheduler.runCurrent()
        assertEquals(visible, vm.state.value)
        assertNull(store.session("sap-a", anna.identity))
        assertEquals(bo.token, store.session("sap-a", bo.identity)?.token)
        complete(boCourse)
        assertFalse(vm.state.value.loading)
        assertEquals(listOf(boCourse), vm.state.value.snapshot?.courses)
    }

    @Test fun switchingSapAccountsIsolatesEvenTheSamePortalIdentity() {
        authenticate("sap-a", anna)
        complete(annaCourse)
        val settings = defaultQuickScheduleSettings.copy(hideTeacher = true)
        vm.saveSettings("sap-a", anna.identity, settings)
        vm.retry("sap-a")
        dispatcher.scheduler.runCurrent()
        val oldRequest = requests.last()

        CurrentAccount.set("sap-b")
        vm.open("sap-b")
        assertTrue(vm.state.value.identities.isEmpty())
        authenticate("sap-b", PortalSession(anna.identity, "separate-token"))
        assertEquals(defaultQuickScheduleSettings, vm.state.value.settings)
        assertNull(vm.state.value.snapshot)
        complete(boCourse)
        oldRequest.result.complete(emptyList())
        dispatcher.scheduler.runCurrent()

        assertEquals(listOf(boCourse), vm.state.value.snapshot?.courses)
        assertEquals(listOf(annaCourse), store.snapshot("sap-a", thisWeek)?.courses)
        assertEquals(settings, store.settings("sap-a", anna.identity))
        assertEquals(anna.token, store.session("sap-a")?.token)
        assertEquals("separate-token", store.session("sap-b")?.token)
    }

    @Test fun switchingRechecksTheCurrentBeijingWeekAndStartsWithItsSavedCourses() {
        for ((portal, course) in listOf(anna to annaCourse, bo to boCourse)) {
            store.saveSession(store.beginLogin("sap-a"), portal)
            val session = requireNotNull(store.session("sap-a"))
            store.saveWeek("sap-a", session, thisWeek, listOf(course), now)
        }
        vm.open("sap-a")
        now = now.plusSeconds(86_400)

        vm.selectIdentity("sap-a", anna.identity)
        dispatcher.scheduler.runCurrent()

        assertEquals(thisWeek, vm.state.value.week)
        assertEquals(listOf(annaCourse), vm.state.value.snapshot?.courses)
        assertTrue(vm.state.value.loading)
        assertEquals(anna.identity, requests.single().session.identity)
        assertEquals(thisWeek, requests.single().week)
    }

    @Test fun anExistingSingleAccountKeepsItsCacheAndDefaultsWhenAddingAStudent() {
        saved["sap-a"] = """
            {"selectedIdentity":"student-a","identities":{"student-a":{"token":"token-a",
             "weeks":{"2026-11-30":{"courses":[],"updatedAtMillis":${now.toEpochMilli()}}}}}}
        """.trimIndent()
        vm.open("sap-a")
        assertEquals(PortalWeekSnapshot(emptyList(), now.toEpochMilli()), vm.state.value.snapshot)
        assertEquals(defaultQuickScheduleSettings, vm.state.value.settings)

        authenticate("sap-a", bo)
        vm.selectIdentity("sap-a", anna.identity)
        assertEquals(PortalWeekSnapshot(emptyList(), now.toEpochMilli()), vm.state.value.snapshot)
        assertEquals(anna.token, store.session("sap-a")?.token)
        assertEquals(2, vm.state.value.identities.size)
    }

    @Test fun expiredSessionKeepsTheWeekAndSettingsAndConfirmedReloginReusesThem() {
        authenticate("sap-a", anna)
        complete(annaCourse)
        val previousWeek = vm.state.value.snapshot
        val settings = defaultQuickScheduleSettings.copy(hideTeacher = true)
        vm.saveSettings("sap-a", anna.identity, settings)
        vm.retry("sap-a")
        dispatcher.scheduler.runCurrent()
        requests.last().result.completeExceptionally(PortalRequestException("学校门户登录已失效", sessionExpired = true))
        dispatcher.scheduler.runCurrent()

        assertTrue(vm.state.value.needsLogin)
        assertEquals(previousWeek, vm.state.value.snapshot)
        assertEquals(settings, vm.state.value.settings)
        assertNull(openStore().session("sap-a", anna.identity))

        vm.close()
        vm.open("sap-a")
        assertTrue(vm.state.value.needsLogin)
        assertEquals(previousWeek, vm.state.value.snapshot)
        authenticate("sap-a", PortalSession(anna.identity, "renewed-token"))
        assertFalse(vm.state.value.needsLogin)
        assertEquals(previousWeek, vm.state.value.snapshot)
        assertEquals(settings, vm.state.value.settings)
        assertEquals(listOf(anna.identity), vm.state.value.identities.map { it.id })

        authenticate("sap-a", PortalSession("local:unconfirmed", "unconfirmed-token", anna.label))
        assertEquals(listOf(anna.identity, "local:unconfirmed"), vm.state.value.identities.map { it.id })
        assertEquals(defaultQuickScheduleSettings, vm.state.value.settings)
        assertNull(vm.state.value.snapshot)
        assertEquals(previousWeek, store.snapshot("sap-a", thisWeek, anna.identity))
    }

    @Test fun removingTheSelectedStudentShowsTheNextStudentAndIgnoresTheOldResponse() {
        authenticate("sap-a", bo)
        complete(boCourse)
        authenticate("sap-a", anna)
        complete(annaCourse)
        vm.retry("sap-a")
        dispatcher.scheduler.runCurrent()
        val pending = requests.last()

        assertTrue(vm.removeIdentity("sap-a", anna.identity))
        assertEquals(bo.identity, vm.state.value.selectedIdentity)
        assertEquals(listOf(boCourse), vm.state.value.snapshot?.courses)
        pending.result.complete(listOf(annaCourse))
        dispatcher.scheduler.runCurrent()

        assertNull(openStore().snapshot("sap-a", thisWeek, anna.identity))
        assertEquals(bo.token, openStore().session("sap-a")?.token)
        assertEquals(listOf(bo.identity), vm.state.value.identities.map { it.id })
        assertTrue(vm.removeIdentity("sap-a", bo.identity))
        assertTrue(vm.state.value.needsLogin)
        assertNull(vm.state.value.snapshot)
    }

    @Test fun returningToTheSameSapAccountKeepsWeeksOfflineAndRejectsAPendingSchoolLogin() {
        authenticate("sap-a", anna)
        complete(annaCourse)
        val cached = vm.state.value.snapshot
        val pendingLogin = vm.beginLogin("sap-a")
        vm.retry("sap-a")
        dispatcher.scheduler.runCurrent()
        val pendingFetch = requests.last()

        store.clearTokens("sap-a")
        CurrentAccount.set(null)
        vm.close()
        CurrentAccount.set("sap-b")
        vm.open("sap-b")
        assertTrue(vm.state.value.identities.isEmpty())
        assertNull(vm.state.value.snapshot)

        CurrentAccount.set("sap-a")
        vm.open("sap-a")
        assertFalse(vm.authenticated(pendingLogin, anna))
        pendingFetch.result.complete(listOf(boCourse))
        dispatcher.scheduler.runCurrent()

        assertTrue(vm.state.value.needsLogin)
        assertEquals(cached, vm.state.value.snapshot)
        assertEquals(cached, store.snapshot("sap-a", thisWeek))
        assertNull(store.session("sap-a"))
    }

    private fun authenticate(owner: String, session: PortalSession) {
        assertTrue(vm.authenticated(vm.beginLogin(owner), session))
    }

    private fun complete(course: PortalCourse) {
        dispatcher.scheduler.runCurrent()
        requests.last().result.complete(listOf(course))
        dispatcher.scheduler.runCurrent()
    }

    private fun openStore() = QuickScheduleStore(
        saved::get,
        { owner, data -> saved[owner] = data },
        revoked::contains,
        { owner, blocked -> if (blocked) revoked.add(owner) else revoked.remove(owner) },
    )

    private class Fetch(val session: PortalSession, val week: PortalWeek) {
        val result = CompletableDeferred<List<PortalCourse>>()
    }
}
