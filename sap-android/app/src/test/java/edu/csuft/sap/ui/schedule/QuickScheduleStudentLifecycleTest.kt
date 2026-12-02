package edu.csuft.sap.ui.schedule

import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalCourse
import edu.csuft.sap.data.schedule.PortalRequestException
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.PortalWeekSnapshot
import edu.csuft.sap.data.schedule.QuickScheduleStore
import edu.csuft.sap.data.schedule.defaultQuickScheduleSettings
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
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
class QuickScheduleStudentLifecycleTest {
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
        vm = QuickScheduleViewModel({ store }, { session, week ->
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
        assertNull(vm.state.value.settings)
        complete(boCourse)
        val second = vm.state.value.snapshot
        val boSettings = defaultQuickScheduleSettings.copy(hideTeacher = true)
        vm.saveSettings("sap-a", bo.identity, boSettings)

        vm.selectIdentity("sap-a", anna.identity)
        assertEquals(listOf("学生甲", "学生乙"), vm.state.value.students.map { it.label })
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
        vm.refreshDisplayedWeek("sap-a")
        dispatcher.scheduler.runCurrent()
        val oldRequest = requests.last()

        CurrentAccount.set("sap-b")
        vm.onForeground("sap-b")
        assertTrue(vm.state.value.students.isEmpty())
        authenticate("sap-b", PortalSession(anna.identity, "separate-token"))
        assertNull(vm.state.value.settings)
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
        store.saveSession(store.beginLogin("sap-a"), anna)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", anna.identity)), thisWeek, listOf(annaCourse), now)
        store.saveSession(store.beginLogin("sap-a"), bo)
        vm.onForeground("sap-a")
        complete(boCourse)

        now = now.plusSeconds(86_400)
        vm.show("sap-a", thisWeek)
        complete(boCourse)
        vm.show("sap-a", thisWeek.next())
        complete(boCourse.copy(date = "2026-12-08"))

        vm.selectIdentity("sap-a", anna.identity)
        dispatcher.scheduler.runCurrent()

        assertEquals(thisWeek, vm.state.value.week)
        assertEquals(listOf(annaCourse), vm.state.value.snapshot?.courses)
        assertTrue(vm.state.value.loading)
        assertEquals(anna.identity, requests.last().session.identity)
        assertEquals(thisWeek, requests.last().week)
        val requestCount = requests.size

        vm.selectIdentity("sap-a", bo.identity)
        dispatcher.scheduler.runCurrent()
        assertEquals(thisWeek, vm.state.value.week)
        assertEquals(listOf(boCourse), vm.state.value.snapshot?.courses)
        assertEquals(requestCount, requests.size)
    }

    @Test fun resumingChecksBeijingMidnightAndIgnoresSuccessForTheWeekBeingBrowsed() {
        val beforeMidnight = Instant.parse("2026-12-01T15:59:50Z")
        now = beforeMidnight
        store.saveSession(store.beginLogin("sap-a"), anna)
        val savedThisWeek = store.saveWeek("sap-a", requireNotNull(store.session("sap-a", anna.identity)), thisWeek, listOf(annaCourse), beforeMidnight)
        val nextWeek = thisWeek.next()

        vm.onForeground("sap-a")
        dispatcher.scheduler.runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(thisWeek, vm.state.value.week)

        vm.show("sap-a", nextWeek)
        val nextCourse = annaCourse.copy(date = "2026-12-08")
        complete(nextCourse)
        vm.onForeground("sap-a")
        dispatcher.scheduler.runCurrent()
        assertEquals(nextWeek, vm.state.value.week)
        assertEquals(listOf(nextWeek), requests.map { it.week })

        now = Instant.parse("2026-12-01T16:00:10Z")
        vm.show("sap-a", nextWeek)
        complete(nextCourse)
        vm.onForeground("sap-a")
        dispatcher.scheduler.runCurrent()
        assertEquals(LocalDate.of(2026, 12, 2), vm.state.value.today)
        assertEquals(thisWeek, vm.state.value.week)
        assertEquals(savedThisWeek, vm.state.value.snapshot)
        assertEquals(listOf(nextWeek, nextWeek, thisWeek), requests.map { it.week })

        requests.last().result.completeExceptionally(IOException("fixture network failure"))
        dispatcher.scheduler.runCurrent()
        assertEquals(savedThisWeek, vm.state.value.snapshot)
        assertEquals(savedThisWeek, store.snapshot("sap-a", thisWeek, anna.identity))
        assertFalse(vm.state.value.loading)

        vm.onForeground("sap-a")
        complete(annaCourse)
        assertEquals(listOf(nextWeek, nextWeek, thisWeek, thisWeek), requests.map { it.week })
        assertEquals(now.toEpochMilli(), vm.state.value.snapshot?.updatedAtMillis)
    }

    @Test fun returningOnMondayRequestsTheNewBeijingWeek() {
        now = Instant.parse("2026-12-06T15:59:50Z")
        store.saveSession(store.beginLogin("sap-a"), anna)
        store.saveWeek("sap-a", requireNotNull(store.session("sap-a", anna.identity)), thisWeek, listOf(annaCourse), now)
        vm.onForeground("sap-a")
        dispatcher.scheduler.runCurrent()
        assertTrue(requests.isEmpty())
        assertEquals(thisWeek, vm.state.value.week)

        now = Instant.parse("2026-12-06T16:00:10Z")
        vm.onForeground("sap-a")
        dispatcher.scheduler.runCurrent()
        assertEquals(thisWeek.next(), vm.state.value.week)
        assertNull(vm.state.value.snapshot)
        assertEquals(anna.identity, requests.single().session.identity)
        assertEquals(thisWeek.next(), requests.single().week)
        assertEquals(listOf(annaCourse), store.snapshot("sap-a", thisWeek, anna.identity)?.courses)
    }

    @Test fun anExistingSingleAccountKeepsItsCacheAndDefaultsWhenAddingAStudent() {
        saved["sap-a"] = """
            {"selectedIdentity":"student-a","identities":{"student-a":{"token":"token-a",
             "weeks":{"2026-11-30":{"courses":[],"updatedAtMillis":${now.toEpochMilli()}}}}}}
        """.trimIndent()
        vm.onForeground("sap-a")
        assertEquals(PortalWeekSnapshot(emptyList(), now.toEpochMilli()), vm.state.value.snapshot)
        assertNull(vm.state.value.settings)

        authenticate("sap-a", bo)
        vm.selectIdentity("sap-a", anna.identity)
        assertEquals(PortalWeekSnapshot(emptyList(), now.toEpochMilli()), vm.state.value.snapshot)
        assertEquals(anna.token, store.session("sap-a")?.token)
        assertEquals(2, vm.state.value.students.size)
    }

    @Test fun expiredSessionKeepsTheWeekAndSettingsAndConfirmedReloginReusesThem() {
        authenticate("sap-a", anna)
        complete(annaCourse)
        val previousWeek = vm.state.value.snapshot
        val settings = defaultQuickScheduleSettings.copy(hideTeacher = true)
        vm.saveSettings("sap-a", anna.identity, settings)
        vm.refreshDisplayedWeek("sap-a")
        dispatcher.scheduler.runCurrent()
        requests.last().result.completeExceptionally(PortalRequestException("学校门户登录已失效", sessionExpired = true))
        dispatcher.scheduler.runCurrent()

        assertTrue(vm.state.value.needsLogin)
        assertEquals(previousWeek, vm.state.value.snapshot)
        assertEquals(settings, vm.state.value.settings)
        assertNull(openStore().session("sap-a", anna.identity))

        vm.close()
        vm.onForeground("sap-a")
        assertTrue(vm.state.value.needsLogin)
        assertEquals(previousWeek, vm.state.value.snapshot)
        authenticate("sap-a", PortalSession(anna.identity, "renewed-token"))
        assertFalse(vm.state.value.needsLogin)
        assertEquals(previousWeek, vm.state.value.snapshot)
        assertEquals(settings, vm.state.value.settings)
        assertEquals(listOf(anna.identity), vm.state.value.students.map { it.id })

        authenticate("sap-a", PortalSession("local:unconfirmed", "unconfirmed-token", anna.label))
        assertEquals(listOf(anna.identity, "local:unconfirmed"), vm.state.value.students.map { it.id })
        assertNull(vm.state.value.settings)
        assertNull(vm.state.value.snapshot)
        assertEquals(previousWeek, store.snapshot("sap-a", thisWeek, anna.identity))
    }

    @Test fun removingTheSelectedStudentShowsTheNextStudentAndIgnoresTheOldResponse() {
        authenticate("sap-a", bo)
        complete(boCourse)
        authenticate("sap-a", anna)
        complete(annaCourse)
        vm.refreshDisplayedWeek("sap-a")
        dispatcher.scheduler.runCurrent()
        val pending = requests.last()

        assertTrue(vm.removeIdentity("sap-a", anna.identity))
        assertEquals(bo.identity, vm.state.value.identity)
        assertEquals(listOf(boCourse), vm.state.value.snapshot?.courses)
        pending.result.complete(listOf(annaCourse))
        dispatcher.scheduler.runCurrent()

        assertNull(openStore().snapshot("sap-a", thisWeek, anna.identity))
        assertEquals(bo.token, openStore().session("sap-a")?.token)
        assertEquals(listOf(bo.identity), vm.state.value.students.map { it.id })
        assertTrue(vm.removeIdentity("sap-a", bo.identity))
        assertTrue(vm.state.value.needsLogin)
        assertNull(vm.state.value.snapshot)
    }

    @Test fun returningToTheSameSapAccountKeepsWeeksOfflineAndRejectsAPendingSchoolLogin() {
        authenticate("sap-a", anna)
        complete(annaCourse)
        val cached = vm.state.value.snapshot
        val pendingLogin = vm.beginLogin("sap-a")
        vm.refreshDisplayedWeek("sap-a")
        dispatcher.scheduler.runCurrent()
        val pendingFetch = requests.last()

        store.clearTokens("sap-a")
        CurrentAccount.set(null)
        vm.close()
        CurrentAccount.set("sap-b")
        vm.onForeground("sap-b")
        assertTrue(vm.state.value.students.isEmpty())
        assertNull(vm.state.value.snapshot)

        CurrentAccount.set("sap-a")
        vm.onForeground("sap-a")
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
