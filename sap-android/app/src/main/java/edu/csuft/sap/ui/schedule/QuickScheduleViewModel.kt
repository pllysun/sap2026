package edu.csuft.sap.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import edu.csuft.sap.data.account.ConnectivityState
import edu.csuft.sap.data.account.CurrentAccount
import edu.csuft.sap.data.schedule.PortalSession
import edu.csuft.sap.data.schedule.PortalWeek
import edu.csuft.sap.data.schedule.QuickPortal
import edu.csuft.sap.data.schedule.QuickScheduleWeeks
import edu.csuft.sap.di.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 把快速课表的翻周状态接到应用依赖和 ViewModel 生命周期上。 */
internal class QuickScheduleViewModel : ViewModel() {
    private val weeks = QuickScheduleWeeks(
        store = Graph.quickScheduleStore,
        portal = QuickPortal { session, week ->
            withContext(Dispatchers.IO) { Graph.quickScheduleClient.fetchWeek(session, week) }
        },
        scope = viewModelScope,
        isOnline = { ConnectivityState.online },
        isCurrentOwner = { CurrentAccount.key == it },
        cachedCalendar = { Graph.academicCalendarRepository.cached() },
        refreshCalendar = { Graph.academicCalendarRepository.dates() },
    )

    val state = weeks.state

    fun open(owner: String) = weeks.open(owner)

    fun show(owner: String, week: PortalWeek) = weeks.show(owner, week)

    fun goToCurrentWeek(owner: String) = weeks.goToCurrentWeek(owner)

    fun selectTerm(owner: String, term: String) = weeks.selectTerm(owner, term)

    fun selectTeachingWeek(owner: String, teachingWeek: Int) = weeks.selectTeachingWeek(owner, teachingWeek)

    fun updateTermSettings(owner: String, manualStartDate: String?, totalWeeks: Int) =
        weeks.updateTermSettings(owner, manualStartDate, totalWeeks)

    fun retry(owner: String) = weeks.retry(owner)

    fun authenticated(owner: String, session: PortalSession) = weeks.authenticated(owner, session)

    fun close() = weeks.close()
}
