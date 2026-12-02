package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickPortal
import edu.csuft.sap.data.schedule.QuickScheduleCalendar
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.di.Graph
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把快速课表的翻周与日历状态接到应用依赖和 ViewModel 生命周期上。 */
internal class QuickScheduleViewModel : ViewModel() {
    private val weeks = QuickScheduleWeeks(
        store = Graph.quickScheduleStore,
        portal = QuickPortal { session, week ->
            withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) }
        },
        scope = viewModelScope,
        isOnline = { ConnectivityState.online },
        isCurrentOwner = { CurrentAccount.key == it },
    )

    private val calendar = QuickScheduleCalendar(
        store = Graph.quickScheduleStore,
        weeks = weeks,
        scope = viewModelScope,
        isOnline = { ConnectivityState.online },
        isCurrentOwner = { CurrentAccount.key == it },
    )

    val state = weeks.state
    val calendarState = calendar.state

    fun open(owner: String) = weeks.open(owner)

    fun show(owner: String, week: PortalWeek) = weeks.show(owner, week)

    fun retry(owner: String) = weeks.retry(owner)

    fun authenticated(owner: String, session: PortalSession) = weeks.authenticated(owner, session)

    fun openCalendarMonth(owner: String, month: YearMonth) = calendar.openMonth(owner, month)

    fun selectCalendarDate(owner: String, date: LocalDate) = calendar.selectDate(owner, date)

    fun retryCalendarDate(owner: String) = calendar.retryDate(owner)

    fun authenticatedCalendar(owner: String, session: PortalSession) = calendar.authenticated(owner, session)

    fun close() {
        weeks.close()
        calendar.close()
    }
}
